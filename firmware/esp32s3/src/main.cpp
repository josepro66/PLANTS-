/**
 * @file    main.cpp
 * @brief   Sistema automatizado de germinacion de precision - Nodo ESP32-S3.
 * @version 1.0.0
 *
 * ARQUITECTURA DE TAREAS (FreeRTOS, 2 nucleos)
 * -------------------------------------------
 *   Core 1 (aplicacion, tiempo real):
 *     - tarea_sensores : muestreo cada 2 s (I2C, ADC1, OneWire asincrono).
 *     - tarea_control  : lazo cerrado cada 500 ms + gestion de pulsos de riego.
 *   Core 0 (protocolos, junto al stack Wi-Fi):
 *     - tarea_red      : MQTT + servidor HTTP cada 100 ms.
 *     - tarea_telemetria: publicacion JSON cada 5 s.
 *
 * Separar el control de la red por nucleos evita que un bloqueo del stack TCP
 * (habitual al reconectar) retrase el lazo termico. Ninguna tarea usa delay()
 * activo: todas ceden CPU con vTaskDelayUntil(), lo que da periodos exactos.
 *
 * Cada tarea esta suscrita al Task Watchdog: si una se cuelga mas de
 * TASK_WDT_TIMEOUT_S segundos, el nodo se reinicia y arranca en FAILSAFE,
 * que es un estado seguro.
 */

#include <Arduino.h>
#include <esp_task_wdt.h>

#include "config.h"
#include "pinout.h"
#include "estado.h"
#include "sensores.h"
#include "actuadores.h"
#include "control.h"
#include "red.h"

// ---------------------------------------------------------------------------
// Boton de usuario: pulsacion larga (>2 s) = paro total / reanudar
// ---------------------------------------------------------------------------
static void revisar_boton() {
  static uint32_t t_pulsado = 0;
  static bool procesado = false;

  const bool pulsado = (digitalRead(PIN_BTN_USER) == LOW);

  if (pulsado && t_pulsado == 0) {
    t_pulsado = millis();
    procesado = false;
  } else if (!pulsado) {
    t_pulsado = 0;
  } else if (!procesado && (millis() - t_pulsado) > 2000UL) {
    procesado = true;
    if (estado_lock(100)) {
      if (g_estado.modo == MODO_PARO) {
        g_estado.modo = MODO_FAILSAFE;      // Reanudar en estado seguro
        Serial.println(F("[BTN] PARO liberado -> FAILSAFE"));
      } else {
        g_estado.modo = MODO_PARO;
        Serial.println(F("[BTN] PARO DE EMERGENCIA activado"));
      }
      estado_unlock();
    }
    actuadores_apagar_todo();
  }
}

// ---------------------------------------------------------------------------
// Tareas
// ---------------------------------------------------------------------------

static void tarea_sensores(void *arg) {
  (void)arg;
  esp_task_wdt_add(nullptr);
  TickType_t ultimo = xTaskGetTickCount();
  for (;;) {
    sensores_task_step();
    esp_task_wdt_reset();
    vTaskDelayUntil(&ultimo, pdMS_TO_TICKS(PERIOD_SENSORS_MS));
  }
}

static void tarea_control(void *arg) {
  (void)arg;
  esp_task_wdt_add(nullptr);
  TickType_t ultimo = xTaskGetTickCount();
  uint32_t contador = 0;
  for (;;) {
    control_task_step();
    revisar_boton();

    // Uptime en segundos, actualizado cada 2 ciclos de 500 ms.
    if ((++contador % 2) == 0 && estado_lock(20)) {
      g_estado.uptime_s = millis() / 1000UL;
      estado_unlock();
    }

    esp_task_wdt_reset();
    vTaskDelayUntil(&ultimo, pdMS_TO_TICKS(PERIOD_CONTROL_MS));
  }
}

static void tarea_red(void *arg) {
  (void)arg;
  esp_task_wdt_add(nullptr);
  TickType_t ultimo = xTaskGetTickCount();
  for (;;) {
    red_task_step();
    esp_task_wdt_reset();
    vTaskDelayUntil(&ultimo, pdMS_TO_TICKS(PERIOD_NET_MS));
  }
}

static void tarea_telemetria(void *arg) {
  (void)arg;
  esp_task_wdt_add(nullptr);
  TickType_t ultimo = xTaskGetTickCount();
  for (;;) {
    red_publicar_telemetria();
    esp_task_wdt_reset();
    vTaskDelayUntil(&ultimo, pdMS_TO_TICKS(PERIOD_TELEMETRY_MS));
  }
}

// ---------------------------------------------------------------------------
// Arranque
// ---------------------------------------------------------------------------

void setup() {
  Serial.begin(115200);
  delay(300);   // Unico delay del firmware: espera a que el USB-CDC enumere.

  Serial.println();
  Serial.println(F("======================================================"));
  Serial.printf ("  Germinador de precision  |  %s  |  fw %s\n",
                 DEVICE_ID, FIRMWARE_VERSION);
  Serial.println(F("======================================================"));

  // ORDEN CRITICO: primero el estado, luego las salidas (a reposo) y solo
  // despues los perifericos. Asi ninguna carga de 12 V o 110 V se energiza
  // durante la inicializacion.
  estado_init();
  actuadores_init();
  sensores_init();
  control_init();
  red_init();

  // --- Task Watchdog ---
#if ESP_ARDUINO_VERSION_MAJOR >= 3
  esp_task_wdt_config_t wdt_cfg = {
      .timeout_ms = TASK_WDT_TIMEOUT_S * 1000,
      .idle_core_mask = 0,      // No vigilamos las tareas idle
      .trigger_panic = true,    // Panic -> reinicio limpio
  };
  esp_task_wdt_reconfigure(&wdt_cfg);
#else
  esp_task_wdt_init(TASK_WDT_TIMEOUT_S, true);
#endif

  // --- Creacion de tareas ---
  // Prioridades: control > sensores > red > telemetria.
  xTaskCreatePinnedToCore(tarea_control,    "control",    4096, nullptr, 4, nullptr, 1);
  xTaskCreatePinnedToCore(tarea_sensores,   "sensores",   4096, nullptr, 3, nullptr, 1);
  xTaskCreatePinnedToCore(tarea_red,        "red",        8192, nullptr, 2, nullptr, 0);
  xTaskCreatePinnedToCore(tarea_telemetria, "telemetria", 6144, nullptr, 1, nullptr, 0);

  Serial.println(F("[SYS] Tareas arrancadas. Estado inicial: FAILSAFE"));
  Serial.println(F("[SYS] Se pasa a AUTO al recibir el primer comando valido."));
}

void loop() {
  // Todo el trabajo vive en tareas FreeRTOS. La tarea loopTask se duerme para
  // no consumir CPU ni tiempo de planificador.
  vTaskDelay(pdMS_TO_TICKS(1000));
}
