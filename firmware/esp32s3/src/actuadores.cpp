/**
 * @file  actuadores.cpp
 * @brief Implementacion de la capa de salida con limites duros de seguridad.
 */

#include "actuadores.h"
#include "config.h"
#include "pinout.h"
#include "estado.h"
#include <math.h>

// ---------------------------------------------------------------------------
// Compatibilidad entre Arduino-ESP32 2.x (ledcSetup/ledcAttachPin/ledcWrite
// por canal) y 3.x (ledcAttach/ledcWrite por pin). Se resuelve en compilacion.
// ---------------------------------------------------------------------------
#if ESP_ARDUINO_VERSION_MAJOR >= 3
  #define PWM_ATTACH(pin, freq, ch) ledcAttach((pin), (freq), PWM_RESOLUTION_BITS)
  #define PWM_WRITE(pin, ch, duty)  ledcWrite((pin), (duty))
#else
  #define PWM_ATTACH(pin, freq, ch)                       \
      do {                                                \
        ledcSetup((ch), (freq), PWM_RESOLUTION_BITS);     \
        ledcAttachPin((pin), (ch));                       \
      } while (0)
  #define PWM_WRITE(pin, ch, duty)  ledcWrite((ch), (duty))
#endif

// Canales LEDC (solo se usan en el core 2.x, inofensivos en 3.x).
enum { CH_HEATER = 0, CH_BLOWER = 1, CH_PUMP = 2, CH_LEDBAR = 3 };

/// Convierte porcentaje 0..100 a duty del temporizador LEDC.
static inline uint32_t pct_a_duty(uint8_t pct) {
  if (pct > 100) pct = 100;
  return ((uint32_t)pct * PWM_MAX_DUTY) / 100U;
}

/// Nivel logico a escribir en el rele segun su polaridad.
static inline int nivel_rele(bool encendido) {
#if RELAY_ACTIVE_LOW
  return encendido ? LOW : HIGH;
#else
  return encendido ? HIGH : LOW;
#endif
}

void actuadores_init() {
  // El rele se configura ANTES que nada y en estado de reposo, para minimizar
  // la ventana en la que la lampara de 110 V podria quedar energizada.
  pinMode(PIN_RELAY_LAMP, OUTPUT);
  digitalWrite(PIN_RELAY_LAMP, nivel_rele(false));

  PWM_ATTACH(PIN_PWM_HEATER, PWM_FREQ_HEATER, CH_HEATER);
  PWM_ATTACH(PIN_PWM_BLOWER, PWM_FREQ_BLOWER, CH_BLOWER);
  PWM_ATTACH(PIN_PWM_PUMP,   PWM_FREQ_PUMP,   CH_PUMP);
  PWM_ATTACH(PIN_PWM_LEDBAR, PWM_FREQ_LEDBAR, CH_LEDBAR);

  pinMode(PIN_STATUS_LED, OUTPUT);
  digitalWrite(PIN_STATUS_LED, LOW);

  actuadores_apagar_todo();
  Serial.println(F("[ACT] Salidas inicializadas en reposo"));
}

void actuadores_apagar_todo() {
  PWM_WRITE(PIN_PWM_HEATER, CH_HEATER, 0);
  PWM_WRITE(PIN_PWM_BLOWER, CH_BLOWER, 0);
  PWM_WRITE(PIN_PWM_PUMP,   CH_PUMP,   0);
  PWM_WRITE(PIN_PWM_LEDBAR, CH_LEDBAR, 0);
  digitalWrite(PIN_RELAY_LAMP, nivel_rele(false));

  if (estado_lock(50)) {
    g_estado.actuadores = Actuadores{};   // Todo a cero / false
    estado_unlock();
  }
}

void actuador_set_calefactor(uint8_t pct) {
  if (pct > MAX_HEATER_PCT) pct = MAX_HEATER_PCT;

  // LIMITE DURO: por encima de HARD_LIMIT_TEMP_C el calefactor se corta pase
  // lo que pase, incluso en MODO_MANUAL. Si el DS18B20 esta caido usamos la
  // temperatura de aire; si tampoco hay, no calentamos a ciegas.
  float t_ref = NAN;
  if (estado_lock(20)) {
    t_ref = g_estado.sensores.temp_sustrato_c;
    if (isnan(t_ref)) t_ref = g_estado.sensores.temp_aire_c;
    estado_unlock();
  }
  if (isnan(t_ref) || t_ref >= HARD_LIMIT_TEMP_C) {
    pct = 0;
  }

  PWM_WRITE(PIN_PWM_HEATER, CH_HEATER, pct_a_duty(pct));
  if (estado_lock(20)) {
    g_estado.actuadores.pwm_calefactor_pct = pct;
    estado_unlock();
  }
}

void actuador_set_ventilador(uint8_t pct) {
  if (pct > 100) pct = 100;
  // Los blower 5015 no arrancan por debajo de ~20% de duty: o se les da un
  // minimo util o se dejan parados, para no dejarlos zumbando y calentandose.
  if (pct > 0 && pct < 20) pct = 20;

  PWM_WRITE(PIN_PWM_BLOWER, CH_BLOWER, pct_a_duty(pct));
  if (estado_lock(20)) {
    g_estado.actuadores.pwm_ventilador_pct = pct;
    estado_unlock();
  }
}

void actuador_set_led(uint8_t pct) {
  if (pct > 100) pct = 100;
  PWM_WRITE(PIN_PWM_LEDBAR, CH_LEDBAR, pct_a_duty(pct));
  if (estado_lock(20)) {
    g_estado.actuadores.pwm_led_pct = pct;
    estado_unlock();
  }
}

void actuador_set_bomba(bool encendida) {
  // La peristaltica se usa en todo/nada: el caudal se dosifica por tiempo,
  // que es mucho mas repetible que dosificar por PWM.
  PWM_WRITE(PIN_PWM_PUMP, CH_PUMP, encendida ? PWM_MAX_DUTY : 0);
  if (estado_lock(20)) {
    g_estado.actuadores.pwm_bomba_pct = encendida ? 100 : 0;
    g_estado.actuadores.bomba_activa  = encendida;
    estado_unlock();
  }
}

void actuador_set_rele_luz(bool encendido) {
  digitalWrite(PIN_RELAY_LAMP, nivel_rele(encendido));
  if (estado_lock(20)) {
    g_estado.actuadores.rele_luz = encendido;
    estado_unlock();
  }
}

void actuadores_gestionar_riego() {
  const uint32_t ahora = millis();
  bool arrancar = false;
  bool parar    = false;

  if (!estado_lock(50)) return;

  // Ventana horaria deslizante para la cuota de bombeo.
  if ((ahora - g_estado.riego_ventana_ms) >= 3600000UL) {
    g_estado.riego_ventana_ms     = ahora;
    g_estado.riego_ms_ultima_hora = 0;
  }

  // --- Fin del pulso en curso ---
  if (g_estado.actuadores.bomba_activa) {
    if ((int32_t)(ahora - g_estado.riego_fin_ms) >= 0) {
      parar = true;
      g_estado.actuadores.bomba_activa = false;
      g_estado.riego_ultimo_ms = ahora;
    }
  }
  // --- Arranque de un pulso pendiente ---
  else if (g_estado.riego_pendiente_ms > 0) {
    uint32_t ms = g_estado.riego_pendiente_ms;
    g_estado.riego_pendiente_ms = 0;          // Se consume siempre la peticion

    // Saturacion por pulso.
    if (ms > MAX_PUMP_PULSE_MS) ms = MAX_PUMP_PULSE_MS;

    const bool en_espera =
        (g_estado.riego_ultimo_ms != 0) &&
        ((ahora - g_estado.riego_ultimo_ms) < MIN_PUMP_INTERVAL_MS);
    const bool sin_cuota =
        (g_estado.riego_ms_ultima_hora + ms) > MAX_PUMP_MS_PER_HOUR;
    const bool sin_agua = !g_estado.sensores.deposito_ok;
    const bool parado   = (g_estado.modo == MODO_PARO);

    if (en_espera || sin_cuota || sin_agua || parado) {
      g_estado.comandos_rechazados++;
    } else {
      g_estado.riego_fin_ms = ahora + ms;
      g_estado.riego_ms_ultima_hora += ms;
      g_estado.actuadores.bomba_activa = true;
      arrancar = true;
    }
  }

  estado_unlock();

  // Las escrituras de GPIO se hacen fuera del mutex para no anidar bloqueos.
  if (arrancar) actuador_set_bomba(true);
  if (parar)    actuador_set_bomba(false);
}
