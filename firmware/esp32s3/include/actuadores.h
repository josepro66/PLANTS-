/**
 * @file  actuadores.h
 * @brief Capa de salida: PWM por LEDC hacia los MOSFET y rele de la lampara.
 *
 * Toda escritura pasa por esta capa, que aplica los limites duros de
 * seguridad definidos en config.h. Ningun otro modulo escribe GPIO de salida.
 */

#pragma once

#include <Arduino.h>

/// Configura los canales LEDC y deja TODAS las salidas en reposo (apagadas).
void actuadores_init();

/// Apaga inmediatamente todas las cargas. Seguro para llamar desde cualquier tarea.
void actuadores_apagar_todo();

/// @name Escritura de consignas (0..100 %). Aplican saturacion y limites.
///@{
void actuador_set_calefactor(uint8_t pct);
void actuador_set_ventilador(uint8_t pct);
void actuador_set_led(uint8_t pct);
void actuador_set_bomba(bool encendida);
void actuador_set_rele_luz(bool encendido);
///@}

/**
 * @brief Gestiona los pulsos de riego (no bloqueante).
 *
 * Toma g_estado.riego_pendiente_ms, valida cuota horaria e intervalo minimo
 * y arranca/detiene la bomba. Llamar en cada ciclo del lazo de control.
 */
void actuadores_gestionar_riego();
