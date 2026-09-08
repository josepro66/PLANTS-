/**
 * @file estado.cpp
 * @brief Implementacion del estado compartido protegido por mutex.
 */

#include "estado.h"
#include "config.h"
#include <string.h>

EstadoGlobal g_estado;

static SemaphoreHandle_t s_mutex = nullptr;

void estado_init() {
  s_mutex = xSemaphoreCreateMutex();
  configASSERT(s_mutex != nullptr);

  memset(&g_estado, 0, sizeof(g_estado));

  // Valores iniciales conservadores: todo apagado, sin enlace todavia.
  g_estado.modo = MODO_FAILSAFE;
  g_estado.sensores.temp_aire_c = NAN;
  g_estado.sensores.humedad_rel_pct = NAN;
  g_estado.sensores.presion_hpa = NAN;
  g_estado.sensores.temp_sustrato_c = NAN;
  g_estado.sensores.humedad_suelo_media_pct = NAN;
  for (int i = 0; i < NUM_SOIL_SENSORS; i++) {
    g_estado.sensores.humedad_suelo_pct[i] = NAN;
  }
  g_estado.cmd_setpoint_temp_c = 25.5f;   // Punto medio de la banda segura
  g_estado.cmd_histeresis_c = 0.5f;
  g_estado.riego_ventana_ms = millis();
}

bool estado_lock(uint32_t timeout_ms) {
  if (s_mutex == nullptr) return false;
  return xSemaphoreTake(s_mutex, pdMS_TO_TICKS(timeout_ms)) == pdTRUE;
}

void estado_unlock() {
  if (s_mutex != nullptr) xSemaphoreGive(s_mutex);
}

EstadoGlobal estado_snapshot() {
  EstadoGlobal copia;
  if (estado_lock(200)) {
    copia = g_estado;
    estado_unlock();
  } else {
    // Nunca devolvemos basura: si no se pudo bloquear, copia sin proteccion
    // (peor caso: un campo inconsistente en un frame de telemetria).
    copia = g_estado;
  }
  return copia;
}

const char *modo_to_str(ModoOperacion m) {
  switch (m) {
    case MODO_AUTO:     return "AUTO";
    case MODO_MANUAL:   return "MANUAL";
    case MODO_FAILSAFE: return "FAILSAFE";
    case MODO_PARO:     return "PARO";
    default:            return "DESCONOCIDO";
  }
}

bool str_to_modo(const char *s, ModoOperacion &out) {
  if (s == nullptr) return false;
  if (!strcasecmp(s, "AUTO"))     { out = MODO_AUTO;     return true; }
  if (!strcasecmp(s, "MANUAL"))   { out = MODO_MANUAL;   return true; }
  if (!strcasecmp(s, "FAILSAFE")) { out = MODO_FAILSAFE; return true; }
  if (!strcasecmp(s, "PARO"))     { out = MODO_PARO;     return true; }
  return false;
}
