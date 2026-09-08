# Arquitectura del sistema

## 1. Vision general

Tres capas desacopladas que se comunican por Wi-Fi. Cada una puede fallar sin
arrastrar a las demas, y esa es la propiedad de diseno mas importante del
sistema: **el cultivo sobrevive a la caida de cualquier componente.**

```mermaid
flowchart TB
    subgraph CAPA1["Capa 1 · Percepcion visual"]
        MOVIL["Smartphone cenital<br/>IP Webcam / DroidCam<br/>GET /shot.jpg"]
    end

    subgraph CAPA2["Capa 2 · Servidor central y motor de IA local"]
        CAP["capture.py<br/>descarga con reintentos"]
        ANA["analyzer.py<br/>ExG + HSV + textura<br/>YOLOv8-nano opcional"]
        AGRO["agronomo.py<br/>maquina de estados<br/>del cultivo"]
        TRANS["transport.py<br/>MQTT / HTTP"]
        DB[("SQLite<br/>historico")]
        WEB["FastAPI + WebSocket<br/>dashboard"]
        CAP --> ANA --> AGRO --> TRANS
        ANA --> DB
        AGRO --> WEB
    end

    subgraph CAPA3["Capa 3 · Controlador mecatronico"]
        ESP["ESP32-S3<br/>FreeRTOS, 2 nucleos"]
        SENS["BME280 · DS18B20<br/>3x capacitivo · boya"]
        ACT["MOSFET LR7843 x4<br/>Rele/SSR AC"]
        SENS --> ESP --> ACT
    end

    MOVIL -->|"HTTP JPEG"| CAP
    TRANS -->|"comandos JSON"| ESP
    ESP -->|"telemetria JSON"| TRANS
    WEB -->|"WebSocket"| NAV["Navegador"]
```

## 2. Reparto de responsabilidades

| Capa | Decide | Escala de tiempo | Si falla… |
|------|--------|------------------|-----------|
| Smartphone | Nada, solo captura | 1 frame/minuto | El servidor sigue gobernando el clima a ciegas con los sensores |
| Servidor | Que fase del cultivo toca y cuales son las consignas | Segundos a dias | El ESP32 entra en contingencia y mantiene 24–27 °C solo |
| ESP32-S3 | Como alcanzar la consigna, en tiempo real | Milisegundos | Nada mas puede salvar el cultivo: por eso es la capa mas conservadora |

El principio rector es: **el servidor optimiza, el microcontrolador mantiene con
vida.** Ninguna decision de la que dependa la supervivencia de las plantulas se
delega a la red.

## 3. El lazo completo, paso a paso

```mermaid
sequenceDiagram
    participant M as Smartphone
    participant S as Servidor IA
    participant E as ESP32-S3
    participant H as Hardware

    loop cada 60 s
        S->>M: GET /shot.jpg
        M-->>S: JPEG cenital
        S->>S: ROI + analizar_cultivo()
        Note over S: cobertura verde, brotes,<br/>focos de moho
        S->>S: agronomo.decidir()
        Note over S: antirrebote de 3 frames<br/>antes de actuar
        S->>E: {"modo":"AUTO","setpoint_temp":26.0,...}
        E-->>S: ACK
    end

    loop cada 500 ms
        E->>H: PWM calefactor por histeresis
        E->>H: PWM blower, rele lampara
        H-->>E: BME280, DS18B20, ADC
    end

    loop cada 5 s
        E->>S: telemetria JSON (MQTT)
        S->>S: guarda en SQLite
        S-->>S: difunde por WebSocket
    end
```

## 4. Modos de operacion del nodo

```mermaid
stateDiagram-v2
    [*] --> FAILSAFE: arranque
    FAILSAFE --> AUTO: llega el primer comando valido
    AUTO --> FAILSAFE: 5 min sin comandos
    AUTO --> MANUAL: comando modo=MANUAL
    MANUAL --> AUTO: comando modo=AUTO
    MANUAL --> FAILSAFE: 5 min sin comandos
    AUTO --> PARO: boton (>2 s) o comando
    MANUAL --> PARO: boton (>2 s) o comando
    FAILSAFE --> PARO: boton (>2 s)
    PARO --> FAILSAFE: boton (>2 s)
```

El nodo **arranca en `FAILSAFE`**, no en `AUTO`: hasta que el servidor no se
identifica, el microcontrolador asume que esta solo y se comporta de forma
conservadora.

### Que hace exactamente la contingencia

Cuando pasan 5 minutos sin un comando valido:

| Actuador | Comportamiento |
|----------|----------------|
| Calefactor | Histeresis dura: enciende al 45 % por debajo de 24 °C, corta por encima de 27 °C. Si no hay lectura de temperatura, **no calienta** |
| Blower | 25 % de renovacion; 70 % si HR > 92 %; 100 % si la temperatura supera la banda |
| Lampara | Fotoperiodo local de 18/6 contado con `millis()` |
| Bomba | Solo responde a ordenes; sin servidor no riega por su cuenta |

La banda 24–27 °C se eligió porque cubre el optimo de germinacion de la mayoria
de hortalizas sin acercarse al umbral de dano (por encima de 30 °C empiezan los
problemas de vigor).

## 5. Maquina de estados del cultivo

```mermaid
stateDiagram-v2
    [*] --> PREGERMINACION
    PREGERMINACION --> GERMINACION: brote verde<br/>confirmado en 3 frames
    GERMINACION --> PLANTULA: cobertura ≥ 3 %
    PLANTULA --> VEGETATIVO: cobertura ≥ 12 %
```

Dos propiedades deliberadas:

- **Es monotona.** Nunca se retrocede. Una sombra, una mano en el encuadre o un
  frame borroso no deben devolver el semillero a oscuridad.
- **Exige confirmacion.** Ningun evento de vision actua a la primera. Hacen
  falta tres frames consecutivos coherentes para cambiar de fase o disparar la
  alerta de hongo; un reflejo del agua de riego no va a encender una lampara de
  110 V ni a poner el blower al maximo.

Consignas por fase:

| Fase | Temp. objetivo | Lampara | Ventilacion |
|------|---------------:|---------|-------------|
| PREGERMINACION | 26 °C | Apagada (oscuridad) | 20 % (minima) |
| GERMINACION | 26 °C | Segun fotoperiodo | Ciclica 30/60 % |
| PLANTULA / VEGETATIVO | 24 °C | Fotoperiodo completo | 50 % con luz, 30 % sin ella |

## 6. Como se decide que hay germinacion o moho

### Vegetacion: por que ExG y no solo HSV

Un umbral HSV puro es muy sensible al balance de blancos del telefono: bajo una
lampara de cultivo, con su fuerte componente rojo y azul, el tono del verde se
desplaza y la mascara se rompe justo cuando mas falta hace.

El **indice de exceso de verde** `ExG = (2G − R − B) / (R + G + B)` es un indice
cromatico normalizado, por lo que es invariante a la intensidad de la
iluminacion. El pipeline usa los dos: ExG aporta robustez frente al cambio de
luz, y la mascara HSV descarta los grises y reflejos de saturacion baja que ExG
puede dejar pasar.

### Patogenos: tres filtros encadenados

El moho aparece como una mancha muy clara, poco saturada y de textura algodonosa
sobre sustrato oscuro. El problema real no es detectarla, sino **no confundirla
con una etiqueta de plastico, un grano de perlita o el borde de la bandeja**.

| Filtro | Descarta |
|--------|----------|
| Color: `S < 60` y `V > 165`, fuera de la mascara de vegetacion dilatada | Hojas, brillo especular sobre hoja mojada |
| Textura: varianza del laplaciano ≥ 12 | Plasticos y superficies lisas |
| Forma: rectangularidad ≤ 0,93 (area / rectangulo rotado minimo) | Etiquetas, marcadores, bordes rectos |

> Se descarto usar la **solidez** del contorno como filtro: una colonia de
> micelio joven es tan compacta como una etiqueta (ambas ~1,0), asi que no
> separa los dos casos. Solo se usa para ponderar la confianza.

### Modelo neuronal opcional

Si se configura `YOLO_MODEL_PATH` con un YOLOv8-nano entrenado, sus detecciones
se anaden a las del detector clasico. **El sistema nunca depende de el:** si
`ultralytics` no esta instalado o el modelo no carga, se registra un aviso y se
sigue funcionando con vision clasica.

## 7. Respuesta ante patogeno

Tiene **prioridad sobre cualquier otra consigna**:

1. Blower al 100 % — bajar la humedad relativa es la medida no quimica mas
   eficaz contra el moho, y es reversible e inocua para las plantulas.
2. Riego inhibido — anadir agua con micelio presente empeora el foco.
3. Alerta `CRITICO` en el dashboard y en el historico.

La alerta usa **histeresis asimetrica**: cuesta 3 frames encenderla y 6
apagarla, porque un falso negativo (dejar de ventilar con moho activo) es mucho
mas caro que un falso positivo (ventilar de mas un rato).

## 8. Capas de seguridad

Cinco barreras independientes, de la mas externa a la mas interna:

| # | Barrera | Donde vive | Protege de |
|---|---------|------------|------------|
| 1 | Validacion de rango de los comandos | `red.cpp` | Bugs del backend, comandos malformados |
| 2 | Limites duros de actuador | `actuadores.cpp` | Consignas peligrosas, incluso en MANUAL |
| 3 | Watchdog de enlace (5 min) → contingencia | `control.cpp` | Caida del servidor, del Wi-Fi o del broker |
| 4 | Task Watchdog de FreeRTOS (30 s) | `main.cpp` | Cuelgue de una tarea del firmware |
| 5 | Paro fisico por boton | `main.cpp` | Cualquier cosa que se les haya escapado a las anteriores |

Limites duros que **ningun comando puede saltarse**:

- Corte del calefactor a 32 °C, y **tambien si no hay lectura de temperatura**
  (es preferible un semillero frio a uno cocido).
- Potencia maxima del calefactor: 90 %.
- Pulso de riego ≤ 15 s, intervalo minimo de 60 s, cuota de 60 s por hora.
- Riego bloqueado con el deposito vacio.

## 9. Protocolo de comunicacion

### Topicos MQTT

| Topico | Sentido | Contenido |
|--------|---------|-----------|
| `cultivo/<id>/telemetria` | ESP32 → servidor | Sensores, actuadores y diagnostico |
| `cultivo/<id>/comando` | Servidor → ESP32 | Consignas (QoS 1) |
| `cultivo/<id>/estado` | ESP32 → servidor | `{"online":true}` retenido + Last Will |
| `cultivo/<id>/ack` | ESP32 → servidor | Confirmacion o rechazo de cada comando |

El **Last Will** hace que el servidor detecte la desaparicion del nodo en
segundos, sin necesidad de sondearlo.

### Comando (todos los campos son opcionales)

```json
{
  "modo": "AUTO",
  "pwm_ventilador": 60,
  "pwm_calefactor": 45,
  "pwm_led": 40,
  "estado_rele_luz": true,
  "setpoint_temp": 26.0,
  "histeresis": 0.5,
  "pulso_riego_ms": 3000
}
```

Que sean opcionales importa: mover un slider del dashboard envia solo esa clave
y no pisa el resto de consignas.

### Telemetria

```json
{
  "device_id": "germinador-01",
  "modo": "AUTO",
  "sensores": {
    "temp_aire_c": 24.3, "humedad_rel_pct": 72.5, "presion_hpa": 1013.2,
    "temp_sustrato_c": 25.8, "vpd_kpa": 0.84, "humedad_suelo_pct": 48.2,
    "humedad_suelo_zonas": [47.1, 49.0, 48.5],
    "deposito_ok": true, "bme280_ok": true, "ds18b20_ok": true
  },
  "actuadores": {
    "pwm_calefactor": 45, "pwm_ventilador": 60, "pwm_led": 40,
    "rele_luz": true, "bomba_activa": false
  },
  "diag": { "rssi_dbm": -58, "heap_libre": 210000 }
}
```

## 10. Concurrencia

### En el ESP32 (FreeRTOS, 2 nucleos)

| Tarea | Nucleo | Prioridad | Periodo |
|-------|-------:|----------:|--------:|
| `control` | 1 | 4 | 500 ms |
| `sensores` | 1 | 3 | 2 s |
| `red` | 0 | 2 | 100 ms |
| `telemetria` | 0 | 1 | 5 s |

Control y red viven en **nucleos distintos** a proposito: un bloqueo del stack
TCP al reconectar (que ocurre) no puede retrasar el lazo termico. El estado
compartido esta protegido por mutex y ninguna tarea usa `delay()`: todas ceden
CPU con `vTaskDelayUntil()`, lo que ademas da periodos exactos.

### En el servidor (asyncio)

| Bucle | Periodo | Cometido |
|-------|--------:|----------|
| `bucle_vision` | 60 s | Captura, analisis, decision y envio |
| `bucle_telemetria` | 5 s | Lectura, latido y difusion por WebSocket |
| `bucle_mantenimiento` | 6 h | Purga del historico |

Todo lo bloqueante (HTTP, OpenCV, SQLite) se despacha con `asyncio.to_thread`,
de modo que el bucle de eventos nunca se queda parado y el dashboard responde
aunque el analisis de imagen este en curso.

El orden dentro del ciclo de vision es deliberado: **primero se decide y se
manda al ESP32, y solo despues se guardan las imagenes y el historico.** El
guardado va aislado en su propio manejador de errores, porque un disco lleno
debe degradar el dashboard, jamas el control ambiental.
