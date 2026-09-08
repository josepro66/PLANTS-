# Diagrama de pinout y esquema de conexiones

> **Seguridad electrica.** Este montaje combina 110/220 V AC con electronica de
> 3,3 V. Lee la seccion [Seguridad](#7-seguridad-obligatoria) ANTES de cablear.
> Un error en la parte de AC puede ser mortal.

---

## 1. Resumen de asignacion de pines (ESP32-S3-WROOM-1)

| GPIO | Funcion | Direccion | Periferico | Notas |
|-----:|---------|-----------|------------|-------|
| 4  | `SOIL_1` | Entrada analogica | Capacitivo zona A | ADC1_CH3 |
| 5  | `SOIL_2` | Entrada analogica | Capacitivo zona B | ADC1_CH4 |
| 6  | `SOIL_3` | Entrada analogica | Capacitivo zona C | ADC1_CH5 |
| 8  | `I2C_SDA` | Bidireccional | BME280 | Pull-up 4,7 kΩ a 3V3 |
| 9  | `I2C_SCL` | Salida | BME280 | Pull-up 4,7 kΩ a 3V3 |
| 10 | `ONEWIRE` | Bidireccional | DS18B20 | Pull-up 4,7 kΩ a 3V3 |
| 14 | `TANK_FLOAT` | Entrada | Boya de nivel | `INPUT_PULLUP`, contacto a GND |
| 15 | `PWM_HEATER` | Salida PWM | MOSFET LR7843 #1 | 1 kHz · pull-down 10 kΩ |
| 16 | `PWM_BLOWER` | Salida PWM | MOSFET LR7843 #2 | 20 kHz · pull-down 10 kΩ |
| 17 | `PWM_PUMP` | Salida PWM | MOSFET LR7843 #3 | 1 kHz · pull-down 10 kΩ |
| 18 | `PWM_LEDBAR` | Salida PWM | MOSFET LR7843 #4 | 20 kHz · pull-down 10 kΩ |
| 21 | `RELAY_LAMP` | Salida digital | Rele / SSR | **Activo en bajo** · pull-**up** 10 kΩ |
| 47 | `STATUS_LED` | Salida digital | LED + 330 Ω | Diagnostico visual |
| 0  | `BTN_USER` | Entrada | Pulsador BOOT | Pulsacion > 2 s = paro total |

### Pines que NO debes usar

| GPIO | Motivo |
|-----:|--------|
| 26–32 | Flash SPI interna del modulo. Usarlos impide arrancar. |
| 33–37 | PSRAM octal (modulos `R8`). Reservados por portabilidad. |
| 19, 20 | USB-OTG D− / D+: consola serie nativa y flasheo. |
| 3, 45, 46 | Pines de *strapping*: condicionan el modo de arranque. |
| Todo ADC2 | **Inutilizable con Wi-Fi activo.** El driver de radio se apropia del ADC2 y las lecturas devuelven error o basura. Por eso los tres sensores de suelo van en ADC1 (GPIO 1–10). |

---

## 2. Arquitectura de alimentacion

Hay **tres dominios de tension** y un unico punto de masa comun:

```
   Red 110/220 V AC
         │
         ├──────────────► Lampara Mars Hydro TS1000 ──► conmutada por el SSR
         │
         └──► Fuente conmutada 12 V / 10 A
                     │
                     ├──► Cargas de 12 V (calefactor, blower, bomba, tira LED)
                     │
                     └──► Convertidor buck (LM2596 / MP1584) ──► 5 V / 3 A
                                                                    │
                                                                    └──► ESP32-S3 (pin 5V)
                                                                         El regulador
                                                                         de la placa
                                                                         genera los 3V3
```

### Dimensionado de la fuente de 12 V

| Carga | Consumo tipico | Pico |
|-------|---------------:|-----:|
| Manta calefactora de sustrato | 2,0 A | 2,5 A |
| Blower 5015 | 0,3 A | 0,6 A (arranque) |
| Bomba peristaltica | 0,3 A | 0,8 A (arranque) |
| Tira LED (1 m) | 1,0 A | 1,2 A |
| Buck 5 V → ESP32 | 0,3 A | 0,5 A |
| **Total** | **3,9 A** | **5,6 A** |

Usa una fuente de **12 V / 10 A** como minimo. Sobredimensionar evita que el
arranque simultaneo de bomba y blower provoque una caida de tension que
reinicie el ESP32.

> **Regla critica de masas:** todas las masas (fuente 12 V, salida del buck,
> GND del ESP32 y GND de los modulos MOSFET) deben unirse en **un unico punto**
> (topologia de estrella). Sin masa comun, la senal PWM del ESP32 no tiene
> referencia y los MOSFET conmutan de forma erratica.

---

## 3. Sensores

### 3.1 BME280 (I2C) — temperatura, humedad y presion ambiente

| BME280 | ESP32-S3 | Nota |
|--------|----------|------|
| VCC | 3V3 | **No a 5 V** salvo que el modulo lleve regulador |
| GND | GND | |
| SDA | GPIO 8 | Pull-up 4,7 kΩ a 3V3 |
| SCL | GPIO 9 | Pull-up 4,7 kΩ a 3V3 |
| SDO | GND | Direccion `0x76` (a 3V3 seria `0x77`) |

El firmware prueba las dos direcciones al arrancar, asi que funciona con
cualquiera de los dos cableados.

### 3.2 Sensores capacitivos de humedad de suelo v1.2 / v2.0

| Sensor | ESP32-S3 |
|--------|----------|
| VCC | **3V3** |
| GND | GND |
| AOUT | GPIO 4 / 5 / 6 |

**Alimentalos a 3,3 V, no a 5 V.** A 5 V la salida analogica llega a ~3,0 V y
satura la entrada del ADC, ademas de degradar el sensor mas rapido.

**Calibracion obligatoria** (cada sensor es distinto): mide el valor crudo con
el sensor al aire (seco) y sumergido hasta la linea marcada, y escribe esos dos
numeros en `SOIL_RAW_DRY` y `SOIL_RAW_WET` de `config.h`.

> Sella con resina epoxi o termorretractil la zona de la electronica, justo por
> encima de la linea de inmersion. Es el punto por donde estos sensores se
> corroen y empiezan a dar lecturas a la deriva.

### 3.3 DS18B20 (OneWire) — temperatura del sustrato

| DS18B20 | ESP32-S3 |
|---------|----------|
| Rojo (VCC) | 3V3 |
| Negro (GND) | GND |
| Amarillo (DATA) | GPIO 10 |

**Resistencia de 4,7 kΩ entre DATA y 3V3.** Sin ella el bus no funciona: es el
fallo numero uno con este sensor.

Clava la sonda en el sustrato **a la profundidad de la semilla** (1–2 cm), no en
el fondo del alveolo: lo que gobierna la germinacion es la temperatura en la
zona radicular.

### 3.4 Boya de nivel del deposito

| Boya | ESP32-S3 |
|------|----------|
| Hilo 1 | GPIO 14 |
| Hilo 2 | GND |

Contacto normalmente abierto con `INPUT_PULLUP`: **cerrado (LOW) = hay agua**.
Cableado a prueba de fallos: si se corta un hilo, el firmware lee "deposito
vacio" e inhibe el riego, en vez de bombear en seco.

---

## 4. Actuadores de 12 V — modulos MOSFET LR7843

Los cuatro modulos se cablean igual. El LR7843 conmuta el **negativo** de la
carga (*low-side switching*):

```
        ┌──────────────── LR7843 ────────────────┐
        │                                        │
  PWM ──┤ SIG                             OUT+ ├──┐
  GND ──┤ GND (comun con el ESP32)        OUT− ├──┼──► Carga de 12 V
        │                                        │  │
  12V ──┤ VIN                              GND  ├──┘
        └────────────────────────────────────────┘
                          ▲
                     GND de la fuente de 12 V
```

| Modulo | Pin SIG | Carga | Frecuencia PWM |
|--------|---------|-------|---------------:|
| #1 | GPIO 15 | Calefactor de sustrato | 1 kHz |
| #2 | GPIO 16 | Blower 5015 | 20 kHz |
| #3 | GPIO 17 | Bomba peristaltica | 1 kHz |
| #4 | GPIO 18 | Tira LED blanca | 20 kHz |

### Por que estas frecuencias

- **Calefactor a 1 kHz:** la inercia termica de la manta filtra el rizado; una
  frecuencia alta solo anadiria conmutaciones y calentaria el MOSFET sin ningun
  beneficio.
- **Blower y LED a 20 kHz:** por encima del limite audible. A 1 kHz el blower
  chirria y la tira LED produce batido (bandas) con el obturador del movil, que
  arruinaria el analisis de imagen.

### Componentes obligatorios en cada canal

1. **Pull-down de 10 kΩ entre SIG y GND.** Durante el reset del ESP32 los GPIO
   quedan en alta impedancia; sin el pull-down la puerta del MOSFET flota y el
   calefactor puede activarse solo mientras arranca la placa.
2. **Diodo de rueda libre** (1N5822 / SS34) en antiparalelo con toda carga
   inductiva (blower y bomba): catodo a +12 V, anodo a OUT−. Absorbe el pico
   inverso al cortar la corriente, que si no destruye el MOSFET.
3. **Condensador electrolitico de 470 µF / 25 V** en la entrada de 12 V, cerca
   de los modulos. Amortigua el pico de arranque de los motores.

---

## 5. Actuador de AC — lampara de cultivo

⚠️ **Esta es la parte peligrosa del montaje.**

```
  Fase (L) de la red ──► COM del rele
                          NO (normalmente abierto) ──► Fase de la lampara
  Neutro (N) ─────────────────────────────────────► Neutro de la lampara
  Tierra (PE) ────────────────────────────────────► Chasis de la lampara
```

| Modulo de rele | ESP32-S3 |
|----------------|----------|
| VCC | 5 V (salida del buck, **no** 3V3) |
| GND | GND |
| IN | GPIO 21 |

- La mayoria de modulos son **activos en bajo**; el firmware lo contempla con
  `RELAY_ACTIVE_LOW` en `pinout.h`. Si el tuyo es activo en alto, pon esa
  macro a `0`.
- Coloca un **pull-up de 10 kΩ entre IN y 5 V** para que el rele permanezca
  abierto mientras el ESP32 arranca.
- Elige un rele/SSR de al menos **10 A**, aunque la TS1000 consuma ~1,5 A: el
  margen evita que los contactos se peguen con el pico de arranque del driver.
- Un **SSR es preferible al rele mecanico**: no tiene contactos que se desgasten
  con miles de ciclos de fotoperiodo y no hace ruido.

---

## 6. Esquema global

```
                          ┌────────────────────────────┐
      Smartphone          │        ESP32-S3            │
      (IP Webcam)         │                            │
           │              │  GPIO 8/9  ──── I2C ───────┼──► BME280
           │ HTTP         │  GPIO 10   ─── OneWire ────┼──► DS18B20 (sustrato)
           ▼              │  GPIO 4/5/6 ── ADC1 ───────┼──► 3x capacitivo de suelo
   ┌───────────────┐      │  GPIO 14   ─── entrada ────┼──► Boya de nivel
   │  Servidor de  │      │                            │
   │   IA local    │◄────►│  GPIO 15 ─► LR7843 #1 ─────┼──► Calefactor 12 V
   │  (Python)     │ MQTT │  GPIO 16 ─► LR7843 #2 ─────┼──► Blower 5015 12 V
   │               │ HTTP │  GPIO 17 ─► LR7843 #3 ─────┼──► Bomba peristaltica
   │  · Vision     │      │  GPIO 18 ─► LR7843 #4 ─────┼──► Tira LED 12 V
   │  · Decision   │      │  GPIO 21 ─► Rele/SSR ──────┼──► Lampara TS1000 (AC)
   │  · Dashboard  │      │                            │
   └───────────────┘      └────────────────────────────┘
           │                            ▲
           │                            │ 5 V
           ▼                    ┌───────┴────────┐
     Navegador web              │  Buck 12→5 V   │
                                └───────┬────────┘
                                        │ 12 V
                                ┌───────┴────────┐
                                │ Fuente 12V/10A │◄── 110/220 V AC
                                └────────────────┘
```

---

## 7. Seguridad obligatoria

1. **Nunca cablees la parte de AC con el sistema enchufado.** Desconecta,
   verifica ausencia de tension y trabaja.
2. **Caja y separacion.** El cableado de AC va en un compartimento cerrado,
   separado fisicamente de la electronica de baja tension. Deja al menos 8 mm
   de distancia entre pistas o cables de AC y los de senal.
3. **Proteccion diferencial.** Alimenta todo el montaje desde una toma con
   diferencial (RCD/GFCI) de 30 mA. Hay agua y electricidad en el mismo mueble.
4. **Fusible.** Pon un fusible de 10 A en la entrada de la fuente de 12 V.
5. **Nunca alimentes cargas de 12 V desde el pin 5 V del ESP32.** El regulador
   de la placa da unos pocos cientos de mA y se destruye.
6. **Prueba por etapas.** Verifica primero los sensores (sin nada de 12 V
   conectado), luego cada actuador de 12 V por separado y solo al final la
   lampara de AC.
7. **Verifica el corte termico antes de dejarlo solo.** Fuerza el calefactor al
   maximo y comprueba con un termometro independiente que el firmware corta a
   32 °C (`HARD_LIMIT_TEMP_C`). Es la proteccion que impide cocer las plantulas.

---

## 8. Lista de materiales (BOM)

| Cant. | Componente | Notas |
|------:|------------|-------|
| 1 | ESP32-S3-WROOM-1 DevKitC (N16R8) | 16 MB flash |
| 1 | BME280 (modulo I2C) | Temperatura, humedad y presion |
| 1 | DS18B20 impermeable | Con cable, sonda de acero |
| 3 | Capacitivo de humedad v1.2 / v2.0 | Sellar con epoxi |
| 4 | Modulo MOSFET LR7843 | Optoacoplado |
| 1 | Rele optoacoplado o SSR ≥ 10 A | SSR recomendado |
| 1 | Fuente conmutada 12 V / 10 A | |
| 1 | Convertidor buck LM2596 / MP1584 | Ajustar a 5,0 V **antes** de conectar el ESP32 |
| 1 | Manta o cable calefactor 12 V | |
| 1 | Blower centrifugo 5015 12 V | |
| 1 | Bomba peristaltica 12 V | Con tubo de silicona |
| 1 | Tira LED blanca 12 V | 1 m |
| 1 | Boya de nivel | Contacto normalmente abierto |
| 3 | Resistencia 4,7 kΩ | Pull-ups de I2C y OneWire |
| 5 | Resistencia 10 kΩ | Pull-down de MOSFET y pull-up del rele |
| 2 | Diodo Schottky 1N5822 / SS34 | Rueda libre en blower y bomba |
| 1 | Condensador 470 µF / 25 V | Desacoplo de 12 V |
| 1 | Smartphone Android/iOS | Con IP Webcam o DroidCam |
