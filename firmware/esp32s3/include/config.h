/**
 * @file    config.h
 * @brief   Parametros de red, calibracion de sensores y limites agronomicos.
 *
 * Las credenciales se inyectan preferentemente desde platformio.ini
 * (build_flags -D WIFI_SSID=...) para no versionar secretos en git.
 */

#pragma once

#include <Arduino.h>

// ===========================================================================
// IDENTIDAD DEL NODO
// ===========================================================================
#ifndef DEVICE_ID
#define DEVICE_ID "germinador-01"
#endif

#define FIRMWARE_VERSION "1.0.0"

// ===========================================================================
// RED
// ===========================================================================
#ifndef WIFI_SSID
#define WIFI_SSID "CAMBIAME_SSID"
#endif
#ifndef WIFI_PASS
#define WIFI_PASS "CAMBIAME_PASSWORD"
#endif

#ifndef MQTT_HOST
#define MQTT_HOST "192.168.1.100"   ///< IP del servidor de IA / broker
#endif
#ifndef MQTT_PORT
#define MQTT_PORT 1883
#endif
#ifndef MQTT_USER
#define MQTT_USER ""
#endif
#ifndef MQTT_PASS
#define MQTT_PASS ""
#endif

/// Prefijo de topicos: cultivo/<DEVICE_ID>/{telemetria,comando,estado,ack}
#define MQTT_TOPIC_PREFIX "cultivo/" DEVICE_ID

#define HTTP_SERVER_PORT 80          ///< API REST local de respaldo

// ===========================================================================
// CADENCIAS (milisegundos)  -- todo el firmware es no bloqueante
// ===========================================================================
#define PERIOD_SENSORS_MS      2000UL   ///< Muestreo de sensores
#define PERIOD_CONTROL_MS      500UL    ///< Lazo de control / actuadores
#define PERIOD_TELEMETRY_MS    5000UL   ///< Publicacion MQTT de telemetria
#define PERIOD_NET_MS          100UL    ///< Bombeo de MQTT + servidor HTTP
#define DS18B20_CONV_MS        800UL    ///< Conversion a 12 bits del DS18B20

// ===========================================================================
// FAIL-SAFE
// ===========================================================================
/// Sin ningun comando valido del servidor durante este tiempo -> contingencia.
#define WATCHDOG_LINK_TIMEOUT_MS   (5UL * 60UL * 1000UL)   // 5 minutos
/// Watchdog hardware por tarea: si una tarea se cuelga, reinicio limpio.
#define TASK_WDT_TIMEOUT_S         30

/// Banda termica segura de contingencia (temperatura de SUSTRATO, DS18B20).
#define FAILSAFE_TEMP_MIN_C        24.0f   ///< Enciende calefactor por debajo
#define FAILSAFE_TEMP_MAX_C        27.0f   ///< Apaga calefactor por encima
#define FAILSAFE_HEATER_PWM_PCT    45      ///< Potencia suave: no quema raices
#define FAILSAFE_BLOWER_PCT        25      ///< Renovacion minima de aire
#define FAILSAFE_HUMIDITY_MAX_PCT  92.0f   ///< Por encima: ventilar al 70%

// ===========================================================================
// LIMITES DE SEGURIDAD ABSOLUTOS (se aplican tambien en modo MANUAL)
// Ningun comando del servidor puede saltarselos: es la ultima linea de
// defensa contra un bug en el backend o un comando malicioso.
// ===========================================================================
#define HARD_LIMIT_TEMP_C          32.0f  ///< Corta calefactor sin excepcion
#define HARD_LIMIT_TEMP_SENSOR_C   40.0f  ///< Lectura imposible -> sensor roto
#define MAX_PUMP_PULSE_MS          15000UL ///< Pulso de riego maximo por orden
#define MIN_PUMP_INTERVAL_MS       60000UL ///< Antiinundacion entre pulsos
#define MAX_PUMP_MS_PER_HOUR       60000UL ///< Cuota horaria total de bombeo
#define MAX_HEATER_PCT             90      ///< Nunca al 100%: margen termico

// ===========================================================================
// FOTOPERIODO LOCAL (usado solo cuando el servidor no manda: contingencia)
// ===========================================================================
#define FAILSAFE_PHOTOPERIOD_ON_H  18   ///< 18 h de luz
#define FAILSAFE_PHOTOPERIOD_OFF_H 6    ///< 6 h de oscuridad

// ===========================================================================
// CALIBRACION DE LOS SENSORES CAPACITIVOS DE HUMEDAD
// Procedimiento (hacerlo una vez por sensor, con el sensor alimentado a 3V3):
//   1. Sensor al aire, seco       -> anotar el valor crudo -> SOIL_RAW_DRY
//   2. Sensor sumergido hasta la  -> anotar el valor crudo -> SOIL_RAW_WET
//      linea marcada, en agua
// El sensor es INVERSO: mas humedad -> menor tension -> menor cuenta ADC.
// ===========================================================================
#define SOIL_RAW_DRY   3000   ///< Cuenta ADC (12 bit) en aire seco
#define SOIL_RAW_WET   1250   ///< Cuenta ADC (12 bit) sumergido
#define SOIL_ADC_SAMPLES 16   ///< Sobremuestreo para filtrar ruido de red

// ===========================================================================
// FILTRADO
// ===========================================================================
/// Filtro exponencial (EMA): 0 = sin filtro, 0.9 = muy lento.
#define EMA_ALPHA 0.30f
