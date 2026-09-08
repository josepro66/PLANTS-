/**
 * @file  sensores.h
 * @brief Adquisicion no bloqueante de BME280, DS18B20 y capacitivos de suelo.
 */

#pragma once

#include <Arduino.h>

/// Inicializa I2C, BME280, OneWire/DS18B20 y el ADC1. Idempotente.
bool sensores_init();

/**
 * @brief Maquina de estados de muestreo. Debe llamarse periodicamente.
 *
 * Nunca bloquea: la conversion del DS18B20 (750 ms a 12 bits) se lanza en un
 * ciclo y se recoge en el siguiente, en lugar de esperar con delay().
 * Actualiza g_estado.sensores bajo mutex.
 */
void sensores_task_step();

/// Calcula el deficit de presion de vapor (kPa) a partir de T y HR.
float calcular_vpd(float temp_c, float hr_pct);

/// Convierte una cuenta cruda del ADC a porcentaje de humedad de suelo.
float soil_raw_a_pct(int raw);
