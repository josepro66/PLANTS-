/**
 * @file  control.cpp
 * @brief Lazo de control cerrado, watchdog de enlace y modo contingencia.
 *
 * FILOSOFIA DE SEGURIDAD
 * ----------------------
 * El ESP32 nunca depende del servidor de IA para sobrevivir. El servidor
 * *optimiza* el cultivo; el microcontrolador *lo mantiene vivo*. Si el enlace
 * cae, el nodo sigue funcionando indefinidamente en una banda termica segura
 * con su propio fotoperiodo, sin ordenes externas.
 */

#include "control.h"
#include "actuadores.h"
#include "config.h"
#include "pinout.h"
#include <math.h>

/// Referencia de tiempo del fotoperiodo local (solo para contingencia).
static uint32_t s_fotoperiodo_t0_ms = 0;
static uint32_t s_ultimo_log_ms = 0;

void control_init() {
  s_fotoperiodo_t0_ms = millis();
}

void control_notificar_comando() {
  if (estado_lock(50)) {
    g_estado.ts_ultimo_comando_ms = millis();
    g_estado.comandos_recibidos++;
    // Recuperar el enlace saca automaticamente del modo contingencia, pero
    // nunca del PARO: de un paro solo se sale con una orden explicita.
    if (g_estado.modo == MODO_FAILSAFE) {
      g_estado.modo = MODO_AUTO;
      Serial.println(F("[CTRL] Enlace recuperado -> MODO_AUTO"));
    }
    estado_unlock();
  }
}

uint8_t calcular_histeresis_calefactor(float temp_actual_c,
                                       float setpoint_c,
                                       float histeresis_c,
                                       uint8_t pwm_actual_pct,
                                       uint8_t pwm_objetivo_pct) {
  // Sin lectura fiable de temperatura NO se calienta: es preferible un
  // semillero frio (crecimiento lento) a uno cocido (perdida total).
  if (isnan(temp_actual_c)) return 0;

  if (histeresis_c < 0.1f) histeresis_c = 0.1f;

  if (temp_actual_c < (setpoint_c - histeresis_c)) {
    return pwm_objetivo_pct;                       // Por debajo: calentar
  }
  if (temp_actual_c > (setpoint_c + histeresis_c)) {
    return 0;                                      // Por encima: cortar
  }
  return pwm_actual_pct;                           // Zona muerta: mantener
}

/**
 * @brief Fotoperiodo local por conteo de millis() (contingencia).
 * @return true si toca luz encendida.
 *
 * millis() desborda a los ~49,7 dias; la resta sin signo es correcta ante el
 * desbordamiento, por lo que el ciclo no se rompe.
 */
static bool fotoperiodo_local_encendido(uint32_t ahora) {
  const uint32_t ciclo_ms =
      (uint32_t)(FAILSAFE_PHOTOPERIOD_ON_H + FAILSAFE_PHOTOPERIOD_OFF_H) * 3600000UL;
  const uint32_t on_ms = (uint32_t)FAILSAFE_PHOTOPERIOD_ON_H * 3600000UL;
  return ((ahora - s_fotoperiodo_t0_ms) % ciclo_ms) < on_ms;
}

/// Consignas del modo contingencia: banda 24-27 C por histeresis simple.
static void calcular_contingencia(const EstadoGlobal &e,
                                  uint8_t &heater, uint8_t &fan,
                                  uint8_t &led, bool &lampara) {
  const float t_sustrato = e.sensores.temp_sustrato_c;
  const float t_ref = isnan(t_sustrato) ? e.sensores.temp_aire_c : t_sustrato;
  const float hr = e.sensores.humedad_rel_pct;

  // --- Calefactor: histeresis dura 24 / 27 C -------------------------
  const uint8_t actual = e.actuadores.pwm_calefactor_pct;
  if (isnan(t_ref)) {
    heater = 0;                                   // Sin sensor, sin calor
  } else if (t_ref < FAILSAFE_TEMP_MIN_C) {
    heater = FAILSAFE_HEATER_PWM_PCT;
  } else if (t_ref > FAILSAFE_TEMP_MAX_C) {
    heater = 0;
  } else {
    heater = actual;                              // Dentro de banda: mantener
  }

  // --- Ventilacion: renovacion minima + control de exceso de humedad --
  fan = FAILSAFE_BLOWER_PCT;
  if (!isnan(hr) && hr > FAILSAFE_HUMIDITY_MAX_PCT) {
    fan = 70;   // Humedad de condensacion: riesgo de damping-off
  }
  if (!isnan(t_ref) && t_ref > FAILSAFE_TEMP_MAX_C) {
    fan = 100;  // Ademas de cortar el calor, disipamos activamente
  }

  // --- Iluminacion: fotoperiodo local ---------------------------------
  lampara = fotoperiodo_local_encendido(millis());
  led = lampara ? 30 : 0;   // Tira LED de apoyo suave
}

void control_task_step() {
  const uint32_t ahora = millis();

  // -------------------------------------------------------------------
  // 1. Watchdog de enlace con el servidor de IA
  // -------------------------------------------------------------------
  if (estado_lock(50)) {
    const bool nunca_hubo_enlace = (g_estado.ts_ultimo_comando_ms == 0);
    const uint32_t silencio_ms = ahora - g_estado.ts_ultimo_comando_ms;

    if (g_estado.modo != MODO_PARO &&
        (nunca_hubo_enlace || silencio_ms > WATCHDOG_LINK_TIMEOUT_MS)) {
      if (g_estado.modo != MODO_FAILSAFE) {
        Serial.printf("[CTRL] Sin comandos desde hace %lu s -> FAILSAFE\n",
                      (unsigned long)(silencio_ms / 1000));
        g_estado.modo = MODO_FAILSAFE;
      }
    }
    estado_unlock();
  }

  // -------------------------------------------------------------------
  // 2. Calculo de consignas segun el modo
  // -------------------------------------------------------------------
  const EstadoGlobal e = estado_snapshot();

  uint8_t heater = 0, fan = 0, led = 0;
  bool lampara = false;

  switch (e.modo) {
    case MODO_PARO:
      // Todo apagado. Unica excepcion: nada. Es un paro real.
      heater = 0; fan = 0; led = 0; lampara = false;
      break;

    case MODO_FAILSAFE:
      calcular_contingencia(e, heater, fan, led, lampara);
      break;

    case MODO_MANUAL:
      // El operador manda, pero los limites duros de la capa de actuadores
      // (HARD_LIMIT_TEMP_C, MAX_HEATER_PCT, cuota de riego) siguen vigentes.
      heater  = e.cmd_pwm_calefactor_pct;
      fan     = e.cmd_pwm_ventilador_pct;
      led     = e.cmd_pwm_led_pct;
      lampara = e.cmd_rele_luz;
      break;

    case MODO_AUTO:
    default:
      // El servidor fija el setpoint termico y el ESP32 cierra el lazo local
      // por histeresis. Asi el control fino de temperatura sigue siendo de
      // tiempo real aunque la red tenga latencia o jitter.
      {
        const float t_ref = isnan(e.sensores.temp_sustrato_c)
                                ? e.sensores.temp_aire_c
                                : e.sensores.temp_sustrato_c;
        heater = calcular_histeresis_calefactor(
            t_ref, e.cmd_setpoint_temp_c, e.cmd_histeresis_c,
            e.actuadores.pwm_calefactor_pct,
            e.cmd_pwm_calefactor_pct > 0 ? e.cmd_pwm_calefactor_pct
                                         : FAILSAFE_HEATER_PWM_PCT);
        fan     = e.cmd_pwm_ventilador_pct;
        led     = e.cmd_pwm_led_pct;
        lampara = e.cmd_rele_luz;
      }
      break;
  }

  // -------------------------------------------------------------------
  // 3. Aplicacion
  // -------------------------------------------------------------------
  actuador_set_calefactor(heater);
  actuador_set_ventilador(fan);
  actuador_set_led(led);
  actuador_set_rele_luz(lampara);
  actuadores_gestionar_riego();

  // LED de estado: fijo en AUTO, parpadeo lento en FAILSAFE, rapido en PARO.
  const uint32_t periodo = (e.modo == MODO_PARO) ? 200
                          : (e.modo == MODO_FAILSAFE) ? 1000 : 0;
  digitalWrite(PIN_STATUS_LED,
               periodo == 0 ? HIGH : ((ahora / periodo) % 2));

  // Traza periodica para depuracion por puerto serie.
  if ((ahora - s_ultimo_log_ms) > 10000UL) {
    s_ultimo_log_ms = ahora;
    Serial.printf("[CTRL] modo=%s Taire=%.1f HR=%.0f%% Tsust=%.1f "
                  "suelo=%.0f%% | heat=%u%% fan=%u%% lamp=%d\n",
                  modo_to_str(e.modo), e.sensores.temp_aire_c,
                  e.sensores.humedad_rel_pct, e.sensores.temp_sustrato_c,
                  e.sensores.humedad_suelo_media_pct, heater, fan, lampara);
  }
}
