# 🌱 Germinador de precision con vision artificial local

Sistema automatizado de cultivo y germinacion acelerada con vision artificial
por IA **100 % local** (sin nube, sin cuentas, sin telemetria de terceros).

Un smartphone hace de camara cenital, un servidor Python analiza cada frame y
decide la estrategia agronomica, y un ESP32-S3 cierra el lazo de control en
tiempo real sobre calefactor, ventilacion, riego e iluminacion.

```
Smartphone (camara IP) ──► Servidor Python (vision + decision) ──► ESP32-S3 (control)
                                      │                                    │
                                      └──── Dashboard web ◄── telemetria ──┘
```

---

## Que hace

- **Detecta la germinacion** por analisis del indice de vegetacion y conmuta
  automaticamente a la fase luminica: enciende la lampara principal y arranca
  la ventilacion ciclica.
- **Mide el crecimiento** como porcentaje de cobertura foliar de la bandeja, y
  guarda la curva completa del cultivo.
- **Detecta moho** de forma temprana sobre el sustrato y responde subiendo la
  ventilacion al 100 %, inhibiendo el riego y alertando.
- **Riega por deficit**, con dosis proporcional a lo seco que este el sustrato
  y proteccion antiinundacion.
- **Sobrevive a sus propios fallos**: si el servidor, el Wi-Fi o el broker
  caen, el ESP32 mantiene el sustrato entre 24 y 27 °C por su cuenta,
  indefinidamente.

---

## Estructura del repositorio

```
.
├── docs/
│   ├── ARQUITECTURA.md      # Diseno del sistema, diagramas y protocolo
│   └── PINOUT.md            # Conexionado pin a pin, BOM y seguridad electrica
├── firmware/esp32s3/        # Firmware C++ (PlatformIO / Arduino core)
│   ├── include/             # pinout.h, config.h, cabeceras de modulo
│   ├── src/                 # sensores, actuadores, control, red, main
│   └── platformio.ini
└── server/                  # Servidor Python
    ├── app/
    │   ├── vision/          # capture.py, analyzer.py
    │   ├── control/         # agronomo.py, transport.py
    │   ├── web/             # Dashboard (HTML + Tailwind + Chart.js)
    │   ├── main.py          # FastAPI, WebSocket, bucles de fondo
    │   ├── storage.py       # Historico SQLite
    │   └── schemas.py       # Contratos entre capas
    ├── tools/
    │   └── simulador_esp32.py   # Emula nodo y camara: prueba sin hardware
    └── tests/               # 38 pruebas
```

---

## Puesta en marcha

### 1. Smartphone (capa de percepcion)

1. Instala **IP Webcam** (Android) o **DroidCam**.
2. Fija el telefono en posicion **cenital**, centrado sobre la bandeja y a una
   altura que la encuadre entera con algo de margen.
3. Arranca el servidor de la app y anota la URL: `http://<IP>:8080/shot.jpg`.
4. En los ajustes de la app: desactiva el apagado de pantalla, fija la
   resolucion (1280×720 sobra) y, si puedes, **bloquea el balance de blancos y
   la exposicion**. Un balance automatico cambia el color de la escena cada vez
   que se enciende la lampara y ensucia la serie historica.

> Deja el telefono enchufado. Una bateria al 100 % permanente lo degrada, asi
> que si tu movil lo permite, limita la carga al 80 %.

### 2. Servidor de IA local

```bash
cd server
python3 -m venv .venv && source .venv/bin/activate
pip install -r requirements.txt

cp .env.example .env
# Edita .env: CAMARA_URL, ESP32_HOST, MQTT_HOST...

uvicorn app.main:app --host 0.0.0.0 --port 8000
```

Dashboard en **http://localhost:8000**

### 3. Firmware del ESP32-S3

```bash
cd firmware/esp32s3
# Pon tus credenciales en platformio.ini (build_flags), no en config.h
pio run -t upload
pio device monitor
```

### 4. Broker MQTT (recomendado)

```bash
sudo apt install mosquitto mosquitto-clients
sudo systemctl enable --now mosquitto
```

Si prefieres no montar broker, pon `TRANSPORTE=http` en el `.env`: el servidor
hablara por REST directamente con el ESP32.

---

## Probarlo todo sin hardware

El simulador emula el nodo **y** la camara, con modelo termico, secado del
sustrato y una bandeja sintetica cuyas plantulas crecen:

```bash
# Terminal 1 — simulador (tiempo acelerado x900: 1 s real ≈ 15 min)
cd server
python tools/simulador_esp32.py --puerto 8090 --velocidad 900

# Terminal 2 — servidor apuntando al simulador
CAMARA_URL=http://127.0.0.1:8090/shot.jpg \
ESP32_HOST=127.0.0.1:8090 \
TRANSPORTE=http \
PERIODO_VISION_S=5 \
uvicorn app.main:app --port 8000
```

Abre http://localhost:8000 y veras el cultivo recorrer sus fases, la histeresis
del calefactor trabajando y el riego dispararse al secarse el sustrato.

Para ver la respuesta ante patogeno, arranca el simulador con `--con-moho`: el
ventilador sube al 100 %, el riego se inhibe y salta la alerta critica.

---

## Pruebas

```bash
cd server && python -m pytest tests -q
```

Cubren los indices de vision, la discriminacion de falsos positivos de moho
(etiquetas lisas, rectangulos rugosos, brillo sobre hoja mojada), el
antirrebote, la monotonia de fase, la logica de riego y la degradacion del
sistema sin camara y sin telemetria.

---

## Configuracion

Todo se ajusta por variables de entorno o `.env` (ver `server/.env.example`).
Los parametros que mas se tocan al poner en marcha una bandeja nueva:

| Variable | Por defecto | Para que sirve |
|----------|------------:|----------------|
| `PERIODO_VISION_S` | 60 | Cada cuanto se analiza un frame |
| `ROI_X0..ROI_Y1` | 0 / 1 | Recorta la bandeja y excluye el entorno |
| `UMBRAL_GERMINACION_PCT` | 0.8 | Cobertura verde que declara germinacion |
| `CONFIRMACIONES_NECESARIAS` | 3 | Frames coherentes antes de actuar |
| `TEMP_GERMINACION_C` | 26.0 | Consigna antes de germinar |
| `TEMP_VEGETATIVO_C` | 24.0 | Consigna una vez emergida la plantula |
| `HUMEDAD_SUELO_MIN_PCT` | 35.0 | Umbral de riego |
| `FOTOPERIODO_HORAS` | 18 | Horas de luz |

### Calibracion imprescindible

1. **Sensores de suelo.** Mide el valor crudo en aire seco y sumergido, y
   escribelos en `SOIL_RAW_DRY` / `SOIL_RAW_WET` de `firmware/esp32s3/include/config.h`.
   Sin esto los porcentajes de humedad no significan nada.
2. **ROI de la bandeja.** Ajusta `ROI_*` para que el analisis solo vea sustrato.
   Cualquier cosa verde fuera de la bandeja falsea la cobertura foliar.
3. **Corte termico.** Antes de dejar el sistema solo, fuerza el calefactor y
   verifica con un termometro independiente que corta a 32 °C.

---

## Modelo de IA opcional

El pipeline funciona completo con vision clasica (ExG + HSV + morfologia +
textura). Si quieres anadir un YOLOv8-nano entrenado sobre tus propias fotos:

```bash
pip install ultralytics
# y en .env:
YOLO_MODEL_PATH=/ruta/al/modelo.pt
```

Sus detecciones se suman a las del detector clasico. Si el modelo no carga, se
registra un aviso y el sistema sigue funcionando: **la IA nunca es un punto
unico de fallo.**

---

## API

| Metodo | Ruta | Descripcion |
|--------|------|-------------|
| `GET` | `/` | Dashboard |
| `GET` | `/api/estado` | Estado completo del sistema |
| `GET` | `/api/frame?anotado=true` | Ultimo frame, con o sin detecciones |
| `POST` | `/api/comando` | Control manual (JSON de consignas) |
| `POST` | `/api/riego?ms=3000` | Fuerza un pulso de riego |
| `POST` | `/api/modo-automatico?activar=true` | Devuelve el mando a la IA |
| `POST` | `/api/analizar-ahora` | Captura y analiza bajo demanda |
| `GET` | `/api/historico/telemetria?horas=24` | Serie ambiental |
| `GET` | `/api/historico/crecimiento` | Curva de cobertura foliar |
| `GET` | `/api/alertas` | Alertas recientes |
| `WS` | `/ws` | Estado en tiempo real |

---

## ⚠️ Seguridad

Este montaje mezcla **110/220 V AC**, agua y electronica de 3,3 V. Antes de
cablear nada, lee la seccion de seguridad de [`docs/PINOUT.md`](docs/PINOUT.md).

Los puntos que no son negociables: diferencial de 30 mA, compartimento cerrado
y separado para el cableado de AC, resistencias de pull-down en las puertas de
los MOSFET (sin ellas el calefactor puede activarse solo durante el arranque) y
masa comun en estrella.

---

## Documentacion

- [`docs/ARQUITECTURA.md`](docs/ARQUITECTURA.md) — diseno, diagramas de
  secuencia y de estados, protocolo MQTT, capas de seguridad y concurrencia.
- [`docs/PINOUT.md`](docs/PINOUT.md) — conexionado pin a pin, alimentacion,
  BOM y procedimiento de montaje seguro.
