/**
 * @file    pinout.h
 * @brief   Mapa de pines del controlador mecatronico (ESP32-S3-WROOM-1 N16R8).
 *
 * CRITERIOS DE ASIGNACION (importante, no cambiar a la ligera):
 *
 *  1) Todos los sensores analogicos van OBLIGATORIAMENTE en ADC1 (GPIO 1..10).
 *     ADC2 queda inutilizable cuando el radio Wi-Fi esta activo: las lecturas
 *     devuelven ESP_ERR_TIMEOUT / valores basura. Los sensores capacitivos de
 *     humedad de suelo se leen continuamente con Wi-Fi encendido, asi que
 *     ADC2 esta prohibido en este proyecto.
 *
 *  2) GPIO reservados que NUNCA deben usarse en el modulo WROOM-1 N16R8:
 *       - GPIO 26..32  -> SPI flash interna (quad).
 *       - GPIO 33..37  -> PSRAM octal (modelos R8). Si tu modulo NO lleva
 *                         PSRAM octal quedan libres, pero los dejamos fuera
 *                         para que el firmware sea portable entre modulos.
 *       - GPIO 19/20   -> USB-OTG D-/D+ (consola serie nativa y flasheo).
 *
 *  3) Pines "strapping" (condicionan el arranque): GPIO 0, 3, 45, 46.
 *     Solo usamos GPIO0 como entrada de boton (ya lleva pull-up y su nivel
 *     en reset es ALTO, por lo que un pulsador a GND no impide el arranque).
 *
 *  4) Las salidas hacia MOSFET/rele deben quedar en BAJO durante el reset.
 *     Los GPIO elegidos (15..18, 21) arrancan en alta impedancia; por eso el
 *     esquema exige una resistencia de pull-down de 10k a GND en la puerta de
 *     cada modulo LR7843 y en la entrada del rele. Sin ese pull-down el
 *     calefactor puede activarse solo durante el arranque.
 */

#pragma once

// ---------------------------------------------------------------------------
// Bus I2C  (BME280: temperatura / humedad relativa / presion ambiental)
// ---------------------------------------------------------------------------
#define PIN_I2C_SDA            8   ///< SDA - pull-up 4.7k a 3V3
#define PIN_I2C_SCL            9   ///< SCL - pull-up 4.7k a 3V3
#define I2C_FREQ_HZ            100000UL  ///< 100 kHz: tolerante a cables largos
#define BME280_ADDR_PRIMARY    0x76      ///< SDO a GND
#define BME280_ADDR_SECONDARY  0x77      ///< SDO a VCC (autodeteccion)

// ---------------------------------------------------------------------------
// Sensores capacitivos de humedad de suelo v1.2 / v2.0  (SOLO ADC1)
// Salida analogica 0..3.0 V aprox. Alimentar a 3V3 (a 5V la salida satura el
// ADC y degrada el sensor). Ver calibracion en config.h.
// ---------------------------------------------------------------------------
#define PIN_SOIL_1             4   ///< ADC1_CH3 - bandeja zona A
#define PIN_SOIL_2             5   ///< ADC1_CH4 - bandeja zona B
#define PIN_SOIL_3             6   ///< ADC1_CH5 - bandeja zona C
#define NUM_SOIL_SENSORS       3

// ---------------------------------------------------------------------------
// DS18B20 - sonda impermeable de temperatura de sustrato (OneWire)
// Requiere pull-up de 4.7k entre DATA y 3V3.
// ---------------------------------------------------------------------------
#define PIN_ONEWIRE            10  ///< ADC1_CH9 usado como GPIO digital

// ---------------------------------------------------------------------------
// Actuadores DC 12 V  -> modulos MOSFET LR7843 optoacoplados (PWM)
// El LR7843 conmuta el NEGATIVO de la carga: V+ de la carga va directo a 12 V
// y V- de la carga entra al borne OUT- del modulo.
// ---------------------------------------------------------------------------
#define PIN_PWM_HEATER         15  ///< Manta/cable calefactor de sustrato 12 V
#define PIN_PWM_BLOWER         16  ///< Ventilador centrifugo blower 5015 12 V
#define PIN_PWM_PUMP           17  ///< Bomba peristaltica de micro-riego 12 V
#define PIN_PWM_LEDBAR         18  ///< Tira LED blanca de apoyo / inspeccion

// ---------------------------------------------------------------------------
// Actuador AC  -> modulo de rele optoacoplado o SSR
// Lampara principal de cultivo (Mars Hydro TS1000, 110/220 V AC).
// ---------------------------------------------------------------------------
#define PIN_RELAY_LAMP         21
/// Muchos modulos de rele chinos son ACTIVOS EN BAJO. Ajustar aqui.
#define RELAY_ACTIVE_LOW       1

// ---------------------------------------------------------------------------
// Entradas digitales auxiliares
// ---------------------------------------------------------------------------
#define PIN_TANK_FLOAT         14  ///< Boya de nivel del deposito (NA a GND)
#define PIN_BTN_USER           0   ///< Boton BOOT: pulsacion larga = paro total
#define PIN_STATUS_LED         47  ///< LED simple de estado (opcional)

// ---------------------------------------------------------------------------
// Canales / frecuencias LEDC (PWM por hardware)
// Frecuencias distintas por carga:
//   - Calefactor: baja frecuencia, la inercia termica filtra el rizado.
//   - Blower:     20 kHz, por encima del rango audible -> silencioso.
//   - Bomba:      1 kHz, suficiente para el motor DC de la peristaltica.
//   - LED:        20 kHz, evita parpadeo visible y batido con la camara.
// ---------------------------------------------------------------------------
#define PWM_RESOLUTION_BITS    12                       ///< 0..4095
#define PWM_MAX_DUTY           ((1 << PWM_RESOLUTION_BITS) - 1)
#define PWM_FREQ_HEATER        1000
#define PWM_FREQ_BLOWER        20000
#define PWM_FREQ_PUMP          1000
#define PWM_FREQ_LEDBAR        20000
