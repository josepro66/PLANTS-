/**
 * @file  sensores.cpp
 * @brief Implementacion de la capa de adquisicion.
 *
 * Estrategia de no bloqueo:
 *   - BME280: lectura I2C de ~2 ms, se hace directamente.
 *   - DS18B20: requestTemperatures() en modo asincrono (setWaitForConversion
 *     false). Se pide la conversion en una pasada y se lee 800 ms despues.
 *   - ADC: sobremuestreo de 16 lecturas (~50 us), despreciable.
 *
 * Todas las magnitudes pasan por un filtro exponencial (EMA) para atenuar el
 * ruido electrico del PWM de 12 V acoplado a los cables de sensor.
 */

#include "sensores.h"
#include "config.h"
#include "pinout.h"
#include "estado.h"

#include <Wire.h>
#include <Adafruit_BME280.h>
#include <OneWire.h>
#include <DallasTemperature.h>
#include <math.h>

static Adafruit_BME280   s_bme;
static OneWire           s_onewire(PIN_ONEWIRE);
static DallasTemperature s_dallas(&s_onewire);
static DeviceAddress     s_ds_addr;

static bool s_bme_ok = false;
static bool s_ds_ok = false;
static bool s_ds_conversion_pendiente = false;
static uint32_t s_ds_conversion_ts = 0;

static const int SOIL_PINS[NUM_SOIL_SENSORS] = {
  PIN_SOIL_1, PIN_SOIL_2, PIN_SOIL_3
};

/// Filtro exponencial tolerante a NaN (la primera muestra inicializa el filtro).
static inline float ema(float previo, float nuevo) {
  if (isnan(previo)) return nuevo;
  return previo + EMA_ALPHA * (nuevo - previo);
}

float calcular_vpd(float temp_c, float hr_pct) {
  if (isnan(temp_c) || isnan(hr_pct)) return NAN;
  // Presion de vapor de saturacion (Tetens), en kPa.
  const float svp = 0.6108f * expf((17.27f * temp_c) / (temp_c + 237.3f));
  const float avp = svp * (hr_pct / 100.0f);
  const float vpd = svp - avp;
  return vpd < 0.0f ? 0.0f : vpd;
}

float soil_raw_a_pct(int raw) {
  // El sensor capacitivo es inverso: seco = cuenta alta, humedo = cuenta baja.
  const float span = (float)(SOIL_RAW_DRY - SOIL_RAW_WET);
  if (span <= 1.0f) return NAN;                 // Calibracion invalida
  float pct = ((float)(SOIL_RAW_DRY - raw) / span) * 100.0f;
  if (pct < 0.0f)   pct = 0.0f;
  if (pct > 100.0f) pct = 100.0f;
  return pct;
}

/// Media de SOIL_ADC_SAMPLES lecturas para promediar el ruido de 50/60 Hz.
static int leer_adc_promediado(int pin) {
  uint32_t acc = 0;
  for (int i = 0; i < SOIL_ADC_SAMPLES; i++) {
    acc += analogRead(pin);
  }
  return (int)(acc / SOIL_ADC_SAMPLES);
}

bool sensores_init() {
  // --- I2C + BME280 ---------------------------------------------------
  Wire.begin(PIN_I2C_SDA, PIN_I2C_SCL, I2C_FREQ_HZ);
  s_bme_ok = s_bme.begin(BME280_ADDR_PRIMARY, &Wire);
  if (!s_bme_ok) {
    // Algunos modulos vienen cableados con SDO a VCC.
    s_bme_ok = s_bme.begin(BME280_ADDR_SECONDARY, &Wire);
  }
  if (s_bme_ok) {
    // Modo normal con sobremuestreo: buen compromiso ruido/consumo para un
    // invernadero, donde las magnitudes cambian lentamente.
    s_bme.setSampling(Adafruit_BME280::MODE_NORMAL,
                      Adafruit_BME280::SAMPLING_X2,   // temperatura
                      Adafruit_BME280::SAMPLING_X1,   // presion
                      Adafruit_BME280::SAMPLING_X16,  // humedad
                      Adafruit_BME280::FILTER_X4,
                      Adafruit_BME280::STANDBY_MS_500);
    Serial.println(F("[SENS] BME280 detectado"));
  } else {
    Serial.println(F("[SENS] ERROR: BME280 no responde en 0x76/0x77"));
  }

  // --- DS18B20 --------------------------------------------------------
  s_dallas.begin();
  s_dallas.setWaitForConversion(false);   // Clave para no bloquear la tarea
  s_ds_ok = s_dallas.getAddress(s_ds_addr, 0);
  if (s_ds_ok) {
    s_dallas.setResolution(s_ds_addr, 12);
    Serial.println(F("[SENS] DS18B20 detectado en el bus OneWire"));
  } else {
    Serial.println(F("[SENS] ERROR: DS18B20 no encontrado (revisa pull-up 4k7)"));
  }

  // --- ADC1 -----------------------------------------------------------
  analogReadResolution(12);
  for (int i = 0; i < NUM_SOIL_SENSORS; i++) {
    // 12 dB de atenuacion -> fondo de escala ~3.1 V, adecuado para el
    // rango de salida del sensor capacitivo alimentado a 3V3.
    analogSetPinAttenuation(SOIL_PINS[i], ADC_11db);
  }

  // --- Entradas digitales --------------------------------------------
  pinMode(PIN_TANK_FLOAT, INPUT_PULLUP);  // Boya NA: cerrada a GND = con agua
  pinMode(PIN_BTN_USER, INPUT_PULLUP);

  return s_bme_ok || s_ds_ok;
}

void sensores_task_step() {
  const uint32_t ahora = millis();

  // ---------------------------------------------------------------
  // 1. Lecturas rapidas (I2C y ADC)
  // ---------------------------------------------------------------
  float t_aire = NAN, hr = NAN, p_hpa = NAN;
  if (s_bme_ok) {
    t_aire = s_bme.readTemperature();
    hr     = s_bme.readHumidity();
    p_hpa  = s_bme.readPressure() / 100.0f;
    // El BME280 devuelve valores absurdos si el bus se corrompe: los filtramos.
    if (t_aire < -40.0f || t_aire > 85.0f) t_aire = NAN;
    if (hr < 0.0f || hr > 100.0f)          hr = NAN;
  }

  float suelo[NUM_SOIL_SENSORS];
  float suma = 0.0f;
  int   validos = 0;
  for (int i = 0; i < NUM_SOIL_SENSORS; i++) {
    const int raw = leer_adc_promediado(SOIL_PINS[i]);
    // Cuenta ~0 o saturada = sensor desconectado o en cortocircuito.
    if (raw < 100 || raw > 4000) {
      suelo[i] = NAN;
    } else {
      suelo[i] = soil_raw_a_pct(raw);
      suma += suelo[i];
      validos++;
    }
  }
  const float suelo_medio = (validos > 0) ? (suma / validos) : NAN;

  const bool deposito_ok = (digitalRead(PIN_TANK_FLOAT) == LOW);

  // ---------------------------------------------------------------
  // 2. DS18B20 asincrono: pedir / recoger
  // ---------------------------------------------------------------
  float t_sustrato = NAN;
  if (s_ds_ok) {
    if (!s_ds_conversion_pendiente) {
      s_dallas.requestTemperatures();          // No bloquea
      s_ds_conversion_pendiente = true;
      s_ds_conversion_ts = ahora;
    } else if ((ahora - s_ds_conversion_ts) >= DS18B20_CONV_MS) {
      const float t = s_dallas.getTempC(s_ds_addr);
      s_ds_conversion_pendiente = false;
      // DEVICE_DISCONNECTED_C == -127; 85 C es el valor de "power-on reset".
      if (t > -55.0f && t < 125.0f && fabsf(t - 85.0f) > 0.01f) {
        t_sustrato = t;
      }
    }
  }

  // ---------------------------------------------------------------
  // 3. Publicacion filtrada en el estado global
  // ---------------------------------------------------------------
  if (estado_lock(50)) {
    Sensores &s = g_estado.sensores;

    if (!isnan(t_aire)) s.temp_aire_c     = ema(s.temp_aire_c, t_aire);
    if (!isnan(hr))     s.humedad_rel_pct = ema(s.humedad_rel_pct, hr);
    if (!isnan(p_hpa))  s.presion_hpa     = ema(s.presion_hpa, p_hpa);
    if (!isnan(t_sustrato)) {
      s.temp_sustrato_c = ema(s.temp_sustrato_c, t_sustrato);
    }
    for (int i = 0; i < NUM_SOIL_SENSORS; i++) {
      if (!isnan(suelo[i])) {
        s.humedad_suelo_pct[i] = ema(s.humedad_suelo_pct[i], suelo[i]);
      }
    }
    if (!isnan(suelo_medio)) {
      s.humedad_suelo_media_pct = ema(s.humedad_suelo_media_pct, suelo_medio);
    }
    s.vpd_kpa      = calcular_vpd(s.temp_aire_c, s.humedad_rel_pct);
    s.deposito_ok  = deposito_ok;
    s.bme280_ok    = s_bme_ok;
    s.ds18b20_ok   = s_ds_ok;
    s.ts_ms        = ahora;

    estado_unlock();
  }
}
