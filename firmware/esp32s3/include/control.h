/**
 * @file  control.h
 * @brief Lazo de control cerrado y logica de contingencia autonoma.
 */

#pragma once

#include <Arduino.h>
#include "estado.h"

/// Inicializa el lazo (arranca el reloj del fotoperiodo local).
void control_init();

/**
 * @brief Un paso del lazo de control. Llamar cada PERIOD_CONTROL_MS.
 *
 * Secuencia:
 *   1. Watchdog de enlace: >5 min sin comandos -> MODO_FAILSAFE.
 *   2. Segun el modo, calcula las consignas de los actuadores.
 *   3. Escribe en la capa de actuadores (que aplica los limites duros).
 */
void control_task_step();

/// Registra que ha llegado un comando valido del servidor (resetea el watchdog).
void control_notificar_comando();

/// Calefactor por histeresis. Expuesto para poder testearlo por separado.
uint8_t calcular_histeresis_calefactor(float temp_actual_c,
                                       float setpoint_c,
                                       float histeresis_c,
                                       uint8_t pwm_actual_pct,
                                       uint8_t pwm_objetivo_pct);
