/**
 * @file  red.h
 * @brief Wi-Fi, cliente MQTT y servidor HTTP REST de respaldo.
 *
 * Protocolo dual a proposito: MQTT es el canal normal (push, bajo consumo,
 * Last Will para detectar caidas); el servidor HTTP local permite operar el
 * nodo desde un navegador aunque el broker este caido.
 */

#pragma once

#include <Arduino.h>

/// Arranca Wi-Fi (no bloqueante), MQTT y el servidor HTTP.
void red_init();

/// Bombea el cliente MQTT, el servidor HTTP y la reconexion. Llamar seguido.
void red_task_step();

/// Publica un frame de telemetria JSON en cultivo/<id>/telemetria.
void red_publicar_telemetria();

/// Serializa el estado completo a JSON (compartido por MQTT y HTTP).
String red_serializar_estado();

/**
 * @brief Aplica un comando JSON venga de donde venga (MQTT o HTTP).
 * @param json  Cuerpo del comando.
 * @param error Mensaje de error si se rechaza.
 * @return true si el comando era valido y se aplico.
 */
bool red_aplicar_comando(const String &json, String &error);
