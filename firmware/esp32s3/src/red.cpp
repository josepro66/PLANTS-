/**
 * @file  red.cpp
 * @brief Implementacion de la capa de comunicaciones.
 */

#include "red.h"
#include "config.h"
#include "pinout.h"
#include "estado.h"
#include "control.h"

#include <WiFi.h>
#include <PubSubClient.h>
#include <WebServer.h>
#include <ArduinoJson.h>
#include <math.h>

static WiFiClient    s_wifi_client;
static PubSubClient  s_mqtt(s_wifi_client);
static WebServer     s_http(HTTP_SERVER_PORT);

static uint32_t s_ultimo_intento_wifi = 0;
static uint32_t s_ultimo_intento_mqtt = 0;
static bool     s_http_iniciado = false;

static const char *TOPIC_TELEMETRIA = MQTT_TOPIC_PREFIX "/telemetria";
static const char *TOPIC_COMANDO    = MQTT_TOPIC_PREFIX "/comando";
static const char *TOPIC_ESTADO     = MQTT_TOPIC_PREFIX "/estado";
static const char *TOPIC_ACK        = MQTT_TOPIC_PREFIX "/ack";

// ---------------------------------------------------------------------------
// Serializacion
// ---------------------------------------------------------------------------

/// Escribe un float en el JSON, o null si es NaN (JSON no admite NaN).
static void set_float(JsonObject obj, const char *k, float v, int decimales = 2) {
  if (isnan(v)) {
    obj[k] = nullptr;
  } else {
    obj[k] = serialized(String(v, decimales));
  }
}

String red_serializar_estado() {
  const EstadoGlobal e = estado_snapshot();

  JsonDocument doc;
  doc["device_id"] = DEVICE_ID;
  doc["fw"]        = FIRMWARE_VERSION;
  doc["modo"]      = modo_to_str(e.modo);
  doc["uptime_s"]  = e.uptime_s;
  doc["ts_ms"]     = millis();

  JsonObject s = doc["sensores"].to<JsonObject>();
  set_float(s, "temp_aire_c",      e.sensores.temp_aire_c);
  set_float(s, "humedad_rel_pct",  e.sensores.humedad_rel_pct);
  set_float(s, "presion_hpa",      e.sensores.presion_hpa, 1);
  set_float(s, "temp_sustrato_c",  e.sensores.temp_sustrato_c);
  set_float(s, "vpd_kpa",          e.sensores.vpd_kpa, 3);
  set_float(s, "humedad_suelo_pct", e.sensores.humedad_suelo_media_pct, 1);
  JsonArray zonas = s["humedad_suelo_zonas"].to<JsonArray>();
  for (int i = 0; i < NUM_SOIL_SENSORS; i++) {
    if (isnan(e.sensores.humedad_suelo_pct[i])) {
      zonas.add(nullptr);
    } else {
      zonas.add(serialized(String(e.sensores.humedad_suelo_pct[i], 1)));
    }
  }
  s["deposito_ok"] = e.sensores.deposito_ok;
  s["bme280_ok"]   = e.sensores.bme280_ok;
  s["ds18b20_ok"]  = e.sensores.ds18b20_ok;

  JsonObject a = doc["actuadores"].to<JsonObject>();
  a["pwm_calefactor"] = e.actuadores.pwm_calefactor_pct;
  a["pwm_ventilador"] = e.actuadores.pwm_ventilador_pct;
  a["pwm_led"]        = e.actuadores.pwm_led_pct;
  a["rele_luz"]       = e.actuadores.rele_luz;
  a["bomba_activa"]   = e.actuadores.bomba_activa;

  JsonObject c = doc["consignas"].to<JsonObject>();
  set_float(c, "setpoint_temp_c", e.cmd_setpoint_temp_c);
  set_float(c, "histeresis_c",    e.cmd_histeresis_c);

  JsonObject d = doc["diag"].to<JsonObject>();
  d["rssi_dbm"]            = e.rssi_dbm;
  d["wifi_ok"]             = e.wifi_ok;
  d["mqtt_ok"]             = e.mqtt_ok;
  d["heap_libre"]          = ESP.getFreeHeap();
  d["reconexiones_wifi"]   = e.reconexiones_wifi;
  d["comandos_recibidos"]  = e.comandos_recibidos;
  d["comandos_rechazados"] = e.comandos_rechazados;
  d["riego_ms_ultima_hora"] = e.riego_ms_ultima_hora;
  d["s_desde_ultimo_comando"] =
      (e.ts_ultimo_comando_ms == 0) ? -1
                                    : (int32_t)((millis() - e.ts_ultimo_comando_ms) / 1000);

  String out;
  serializeJson(doc, out);
  return out;
}

// ---------------------------------------------------------------------------
// Comandos
// ---------------------------------------------------------------------------

/// Satura un entero a [0,100] y avisa si venia fuera de rango.
static uint8_t saturar_pct(int v, bool &fuera_de_rango) {
  if (v < 0)   { fuera_de_rango = true; return 0; }
  if (v > 100) { fuera_de_rango = true; return 100; }
  return (uint8_t)v;
}

bool red_aplicar_comando(const String &json, String &error) {
  JsonDocument doc;
  const DeserializationError err = deserializeJson(doc, json);
  if (err) {
    error = String("JSON invalido: ") + err.c_str();
    return false;
  }
  if (!doc.is<JsonObject>()) {
    error = "Se esperaba un objeto JSON";
    return false;
  }

  bool fuera_de_rango = false;

  if (!estado_lock(200)) {
    error = "Estado ocupado";
    return false;
  }

  // --- modo ---
  if (doc["modo"].is<const char *>()) {
    ModoOperacion m;
    if (str_to_modo(doc["modo"], m)) {
      g_estado.modo = m;
    } else {
      estado_unlock();
      error = "Modo desconocido";
      return false;
    }
  }

  // --- consignas de actuadores ---
  if (doc["pwm_ventilador"].is<int>()) {
    g_estado.cmd_pwm_ventilador_pct = saturar_pct(doc["pwm_ventilador"], fuera_de_rango);
  }
  if (doc["pwm_calefactor"].is<int>()) {
    g_estado.cmd_pwm_calefactor_pct = saturar_pct(doc["pwm_calefactor"], fuera_de_rango);
  }
  if (doc["pwm_led"].is<int>()) {
    g_estado.cmd_pwm_led_pct = saturar_pct(doc["pwm_led"], fuera_de_rango);
  }
  if (doc["estado_rele_luz"].is<bool>()) {
    g_estado.cmd_rele_luz = doc["estado_rele_luz"];
  }

  // --- consigna termica ---
  if (doc["setpoint_temp"].is<float>()) {
    float sp = doc["setpoint_temp"];
    // Se acota a un rango agronomicamente sensato: ni congelar ni cocer.
    if (sp < 15.0f) { sp = 15.0f; fuera_de_rango = true; }
    if (sp > 30.0f) { sp = 30.0f; fuera_de_rango = true; }
    g_estado.cmd_setpoint_temp_c = sp;
  }
  if (doc["histeresis"].is<float>()) {
    float h = doc["histeresis"];
    if (h < 0.1f) h = 0.1f;
    if (h > 5.0f) h = 5.0f;
    g_estado.cmd_histeresis_c = h;
  }

  // --- pulso de riego ---
  if (doc["pulso_riego_ms"].is<uint32_t>()) {
    uint32_t ms = doc["pulso_riego_ms"];
    if (ms > MAX_PUMP_PULSE_MS) { ms = MAX_PUMP_PULSE_MS; fuera_de_rango = true; }
    // Se encola; actuadores_gestionar_riego() valida cuota, nivel e intervalo.
    g_estado.riego_pendiente_ms = ms;
  }

  estado_unlock();

  // Cualquier comando bien formado cuenta como senal de vida del servidor.
  control_notificar_comando();

  error = fuera_de_rango ? "Aplicado con saturacion de rango" : "";
  return true;
}

// ---------------------------------------------------------------------------
// MQTT
// ---------------------------------------------------------------------------

static void mqtt_callback(char *topic, byte *payload, unsigned int len) {
  String body;
  body.reserve(len + 1);
  for (unsigned int i = 0; i < len; i++) body += (char)payload[i];

  String error;
  const bool ok = red_aplicar_comando(body, error);

  JsonDocument ack;
  ack["ok"] = ok;
  ack["topic"] = topic;
  if (error.length()) ack["detalle"] = error;
  String salida;
  serializeJson(ack, salida);
  s_mqtt.publish(TOPIC_ACK, salida.c_str());

  if (!ok) Serial.printf("[MQTT] Comando rechazado: %s\n", error.c_str());
}

static void mqtt_intentar_conexion() {
  if (WiFi.status() != WL_CONNECTED) return;
  const uint32_t ahora = millis();
  if ((ahora - s_ultimo_intento_mqtt) < 5000UL) return;  // Backoff
  s_ultimo_intento_mqtt = ahora;

  Serial.print(F("[MQTT] Conectando... "));
  // Last Will: si el nodo desaparece, el servidor lo sabe en segundos.
  const bool ok = s_mqtt.connect(
      DEVICE_ID,
      strlen(MQTT_USER) ? MQTT_USER : nullptr,
      strlen(MQTT_PASS) ? MQTT_PASS : nullptr,
      TOPIC_ESTADO, 1, true, "{\"online\":false}");

  if (ok) {
    Serial.println(F("conectado"));
    s_mqtt.publish(TOPIC_ESTADO, "{\"online\":true}", true);
    s_mqtt.subscribe(TOPIC_COMANDO, 1);
  } else {
    Serial.printf("fallo rc=%d\n", s_mqtt.state());
  }
  if (estado_lock(50)) { g_estado.mqtt_ok = ok; estado_unlock(); }
}

void red_publicar_telemetria() {
  if (!s_mqtt.connected()) return;
  const String payload = red_serializar_estado();
  // PubSubClient trunca por defecto a 256 bytes: el buffer se amplia en init.
  if (!s_mqtt.publish(TOPIC_TELEMETRIA, payload.c_str())) {
    Serial.println(F("[MQTT] Fallo al publicar telemetria"));
  }
}

// ---------------------------------------------------------------------------
// Servidor HTTP de respaldo
// ---------------------------------------------------------------------------

static void http_cors() {
  s_http.sendHeader("Access-Control-Allow-Origin", "*");
  s_http.sendHeader("Access-Control-Allow-Headers", "Content-Type");
  s_http.sendHeader("Access-Control-Allow-Methods", "GET,POST,OPTIONS");
}

static void handle_estado() {
  http_cors();
  s_http.send(200, "application/json", red_serializar_estado());
}

static void handle_comando() {
  http_cors();
  if (s_http.method() == HTTP_OPTIONS) { s_http.send(204); return; }

  const String body = s_http.arg("plain");
  String error;
  if (red_aplicar_comando(body, error)) {
    s_http.send(200, "application/json",
                String("{\"ok\":true,\"detalle\":\"") + error + "\"}");
  } else {
    s_http.send(400, "application/json",
                String("{\"ok\":false,\"error\":\"") + error + "\"}");
  }
}

static void handle_ping() {
  http_cors();
  // Endpoint barato para que el servidor mantenga vivo el watchdog de enlace.
  control_notificar_comando();
  s_http.send(200, "application/json", "{\"pong\":true}");
}

static void handle_no_encontrado() {
  http_cors();
  s_http.send(404, "application/json", "{\"error\":\"ruta desconocida\"}");
}

// ---------------------------------------------------------------------------
// Ciclo de vida
// ---------------------------------------------------------------------------

void red_init() {
  WiFi.mode(WIFI_STA);
  WiFi.setSleep(false);            // Latencia estable para el lazo de control
  WiFi.setAutoReconnect(true);
  WiFi.setHostname(DEVICE_ID);
  WiFi.begin(WIFI_SSID, WIFI_PASS);
  s_ultimo_intento_wifi = millis();

  s_mqtt.setServer(MQTT_HOST, MQTT_PORT);
  s_mqtt.setCallback(mqtt_callback);
  s_mqtt.setBufferSize(1536);      // La telemetria completa no cabe en 256 B
  s_mqtt.setKeepAlive(30);

  s_http.on("/api/estado",  HTTP_GET,  handle_estado);
  s_http.on("/api/comando", HTTP_POST, handle_comando);
  s_http.on("/api/comando", HTTP_OPTIONS, handle_comando);
  s_http.on("/api/ping",    HTTP_GET,  handle_ping);
  s_http.onNotFound(handle_no_encontrado);
}

void red_task_step() {
  const uint32_t ahora = millis();
  const bool conectado = (WiFi.status() == WL_CONNECTED);

  // --- Reconexion Wi-Fi con reintento cada 10 s ----------------------
  if (!conectado) {
    if (s_http_iniciado) { s_http.stop(); s_http_iniciado = false; }
    if ((ahora - s_ultimo_intento_wifi) > 10000UL) {
      s_ultimo_intento_wifi = ahora;
      Serial.println(F("[WIFI] Reintentando conexion..."));
      WiFi.disconnect();
      WiFi.begin(WIFI_SSID, WIFI_PASS);
      if (estado_lock(50)) { g_estado.reconexiones_wifi++; estado_unlock(); }
    }
  } else if (!s_http_iniciado) {
    s_http.begin();
    s_http_iniciado = true;
    Serial.print(F("[WIFI] Conectado. IP: "));
    Serial.println(WiFi.localIP());
  }

  if (estado_lock(20)) {
    g_estado.wifi_ok  = conectado;
    g_estado.rssi_dbm = conectado ? WiFi.RSSI() : 0;
    g_estado.mqtt_ok  = s_mqtt.connected();
    estado_unlock();
  }

  // --- MQTT ----------------------------------------------------------
  if (conectado) {
    if (!s_mqtt.connected()) {
      mqtt_intentar_conexion();
    } else {
      s_mqtt.loop();
    }
    if (s_http_iniciado) s_http.handleClient();
  }
}
