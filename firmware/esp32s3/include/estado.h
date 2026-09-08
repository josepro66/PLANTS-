/**
 * @file    estado.h
 * @brief   Estado compartido entre tareas FreeRTOS y tipos comunes.
 *
 * El estado vive en una unica estructura protegida por mutex. Todas las
 * tareas (sensores, control, red) acceden a traves de estado_lock()/unlock()
 * o de los helpers atomicos, de forma que no hay condiciones de carrera
 * entre el core 0 (red) y el core 1 (control en tiempo real).
 */

#pragma once

#include <Arduino.h>
#include <freertos/FreeRTOS.h>
#include <freertos/semphr.h>
#include "pinout.h"

/// Modo de operacion del controlador.
enum ModoOperacion : uint8_t {
  MODO_AUTO = 0,     ///< Obedece consignas del servidor de IA
  MODO_MANUAL = 1,   ///< Obedece valores fijos enviados por el operador
  MODO_FAILSAFE = 2, ///< Sin enlace: histeresis local autonoma
  MODO_PARO = 3      ///< Paro total (boton fisico o comando de emergencia)
};

/// Lecturas de sensores ya filtradas y convertidas a unidades de ingenieria.
struct Sensores {
  float temp_aire_c;        ///< BME280
  float humedad_rel_pct;    ///< BME280
  float presion_hpa;        ///< BME280
  float temp_sustrato_c;    ///< DS18B20
  float vpd_kpa;            ///< Deficit de presion de vapor calculado
  float humedad_suelo_pct[NUM_SOIL_SENSORS];
  float humedad_suelo_media_pct;
  bool  deposito_ok;        ///< Boya de nivel
  bool  bme280_ok;
  bool  ds18b20_ok;
  uint32_t ts_ms;           ///< millis() de la ultima actualizacion
};

/// Consignas efectivas aplicadas a los actuadores.
struct Actuadores {
  uint8_t pwm_calefactor_pct;
  uint8_t pwm_ventilador_pct;
  uint8_t pwm_led_pct;
  uint8_t pwm_bomba_pct;     ///< Normalmente 0 o 100 (pulsos)
  bool    rele_luz;
  bool    bomba_activa;      ///< True mientras dura un pulso de riego
};

/// Estado global del nodo.
struct EstadoGlobal {
  Sensores    sensores;
  Actuadores  actuadores;
  ModoOperacion modo;

  // --- Consignas recibidas del servidor (validas en MODO_AUTO/MANUAL) ---
  uint8_t cmd_pwm_ventilador_pct;
  uint8_t cmd_pwm_calefactor_pct;
  uint8_t cmd_pwm_led_pct;
  bool    cmd_rele_luz;
  float   cmd_setpoint_temp_c;   ///< Consigna de temperatura de sustrato
  float   cmd_histeresis_c;

  // --- Enlace con el servidor ---
  uint32_t ts_ultimo_comando_ms; ///< Para el watchdog de enlace
  bool     wifi_ok;
  bool     mqtt_ok;
  int32_t  rssi_dbm;

  // --- Riego ---
  uint32_t riego_pendiente_ms;   ///< Pulso solicitado, aun no ejecutado
  uint32_t riego_fin_ms;         ///< millis() en que debe parar la bomba
  uint32_t riego_ultimo_ms;      ///< Antiinundacion
  uint32_t riego_ms_ultima_hora; ///< Cuota horaria consumida
  uint32_t riego_ventana_ms;     ///< Inicio de la ventana horaria actual

  // --- Diagnostico ---
  uint32_t uptime_s;
  uint32_t reconexiones_wifi;
  uint32_t comandos_recibidos;
  uint32_t comandos_rechazados;
};

extern EstadoGlobal g_estado;

/// Inicializa el mutex del estado. Llamar antes de crear las tareas.
void estado_init();

/// Toma el mutex del estado. Devuelve false si expira el timeout.
bool estado_lock(uint32_t timeout_ms = 100);

/// Libera el mutex del estado.
void estado_unlock();

/// Copia atomica del estado completo (para serializar sin bloquear mucho).
EstadoGlobal estado_snapshot();

/// Nombre legible del modo, para JSON y logs.
const char *modo_to_str(ModoOperacion m);

/// Convierte una cadena a modo; devuelve false si no se reconoce.
bool str_to_modo(const char *s, ModoOperacion &out);
