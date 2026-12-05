# ⌚ Reloj V45: app propia (sustituye a HBand)

App Android hecha a medida para el smartwatch **V45** (y otros relojes que usan
**HBand**). Usa el **SDK oficial de Veepoo**, el fabricante detrás de HBand,
publicado con licencia Apache-2.0. Habla con el reloj con el mismo protocolo que HBand,
sin cuentas, sin nube y sin publicidad.

> ⚠️ El reloj solo admite **una app conectada a la vez**. Mientras uses esta app,
> **cierra HBand** (Ajustes → Aplicaciones → HBand → Forzar detención) o desinstálala.

## Qué hace

| Pantalla | Funciones |
|---|---|
| **Inicio** | Estado de conexión, batería, firmware, pasos/distancia/calorías de hoy con meta, hacer vibrar el reloj, detener la alarma de "buscar teléfono" |
| **Medir** | Pulso, oxígeno en sangre (SpO2) y presión arterial **en vivo** (si el reloj lo admite), con parada automática |
| **Historial** | Lee del reloj el sueño y el pulso/pasos de cada media hora, los **guarda en el teléfono** (el reloj solo guarda ~3 días), gráficas por día y **exportación a CSV** (Excel / Google Sheets) |
| **Avisos** | Reenvía al reloj las notificaciones de **cualquier app** (WhatsApp, Telegram, Instagram, Gmail, llamadas, SMS, bancos…), con interruptor por app, horario "no molestar" y envío de mensajes personalizados |
| **Ajustes** | Perfil (para calorías), reloj en español, girar muñeca, aviso de sedentarismo, alarma de pulso, conexión, registro técnico y ayuda para que HyperOS no cierre la app |

Además:
- **Reconexión automática** con espera creciente si el reloj se aleja o se apaga el Bluetooth.
- **Servicio en segundo plano** (notificación fija discreta) para seguir conectado con la pantalla apagada; se reinicia al encender el teléfono.
- **Buscar teléfono desde el reloj**: el teléfono suena aunque esté en silencio.

## Instalar en el teléfono (sin PC)

1. Desde el teléfono abre **github.com/josepro66/PLANTS-/releases** y descarga **`RelojV45.apk`**
   (release "Reloj V45").
2. Ábrelo. Si Android lo pide, permite "instalar apps desconocidas" para tu navegador.
3. Abre **Reloj V45**, da el permiso de **Dispositivos cercanos** y pulsa **Buscar reloj**.
4. Toca tu V45 en la lista. Al conectar pasará a la pantalla principal.
5. En **Avisos** → **Dar acceso a notificaciones** → activa "Reloj V45".
   Después pulsa **Activar en el reloj todos los tipos de aviso**.
6. En **Ajustes** → sección "Que no se desconecte (HyperOS)": quita la restricción de batería
   y activa **Inicio automático**.

Cada vez que se cambia el código de `reloj-v45/`, GitHub Actions compila un APK nuevo y
reemplaza el de Releases. Se instala **encima** del anterior y no pierdes tus datos.

## Compilar en un PC (opcional)

```bash
cd reloj-v45
./tools/descargar_sdk.sh      # descarga el SDK de Veepoo en app/libs (no se versiona)
./gradlew assembleDebug       # o abre la carpeta en Android Studio
```

## Estructura

```
reloj-v45/
├── app/src/main/java/com/relojv45/app/
│   ├── watch/WatchManager.kt      # Toda la comunicacion con el reloj (SDK Veepoo)
│   ├── watch/AppMapping.kt        # App Android -> icono de aviso en el reloj
│   ├── service/NotificationForwarder.kt  # Reenvio de notificaciones
│   ├── service/WatchService.kt    # Mantiene la conexion en segundo plano
│   ├── service/FindPhoneAlarm.kt  # "Buscar telefono" desde el reloj
│   ├── data/                      # Preferencias e historial local (JSON por dia)
│   └── ui/                        # Pantallas en Jetpack Compose
└── tools/descargar_sdk.sh         # Descarga el SDK oficial (version fijada)
```

## Notas

- Las mediciones del reloj son **orientativas**: no es un dispositivo médico.
- El SDK oficial está en <https://github.com/HBandSDK/Android_Ble_SDK>, en una versión fijada en
  `tools/descargar_sdk.sh`.
- Si algo falla, en **Ajustes → Registro técnico** puedes ver y compartir lo que pasa entre la app y el reloj.
