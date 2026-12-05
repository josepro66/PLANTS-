package com.relojv45.app.watch

/** Nombres en espanol de las funciones internas del SDK de Veepoo. */
object WatchLabels {
    private val switches = mapOf(
        "MetricSystem" to "Sistema métrico (km, kg)",
        "AutoHeartDetect" to "Medir el pulso automáticamente todo el día",
        "AutoBpDetect" to "Medir la presión automáticamente",
        "SportOverRemain" to "Aviso de exceso de ejercicio",
        "VoiceBpHeart" to "Anunciar pulso y presión",
        "FindPhoneUi" to "\"Buscar teléfono\" en el reloj",
        "SecondsWatch" to "Cronómetro en el reloj",
        "LowSpo2hRemain" to "Aviso de oxígeno bajo",
        "Skin" to "Ajuste para piel oscura",
        "AutoHrv" to "Medir variabilidad cardiaca (HRV) automáticamente",
        "AutoIncall" to "Contestar llamadas automáticamente en el reloj",
        "DisconnectRemind" to "Vibrar si el reloj se separa del teléfono",
        "SOS" to "Botón SOS",
        "Ppg" to "Sueño científico (más preciso)",
        "MusicControl" to "Control de música en el reloj",
        "LongClickLockScreen" to "Bloquear pantalla con pulsación larga",
        "MessageScreenLight" to "Encender la pantalla al llegar un aviso",
        "AutoTemperatureDetect" to "Medir temperatura automáticamente",
        "EcgAlwaysOpen" to "ECG siempre activo",
        "BloodGlucoseDetection" to "Glucosa (estimación) automática",
        "METDetect" to "Medir MET (intensidad) automáticamente",
        "StressDetect" to "Medir estrés automáticamente",
        "BloodComponentDetect" to "Componentes de la sangre (estimación)",
        "FallDetection" to "Detección de caídas",
        "AbnormalHeartRateTrend" to "Aviso de tendencia anormal del pulso",
        "PowerOnOffVoice" to "Sonido al encender y apagar",
        "ManualMeasureTone" to "Tono al medir manualmente",
    )

    private val features = mapOf(
        "HeartDetect" to "Pulso", "Bp" to "Presión arterial", "Spo2H" to "Oxígeno en sangre (SpO2)",
        "Alarm2" to "Alarmas con días", "TextAlarm" to "Alarmas con texto", "CountDown" to "Temporizador",
        "Drink" to "Recordatorio de beber agua", "Longseat" to "Aviso de sedentarismo", "HeartWaring" to "Alarma de pulso",
        "Camera" to "Disparador de cámara", "Fatigue" to "Fatiga", "Women" to "Salud femenina",
        "ScreenLight" to "Brillo de pantalla", "SportModel" to "Modos deportivos", "MultSportModel" to "Varios deportes",
        "NightTurnSetting" to "Girar muñeca", "ScreenStyleFunction" to "Cambiar esfera", "BeathFunction" to "Respiración guiada",
        "HrvFunction" to "Variabilidad cardiaca (HRV)", "AllDayHrvFunc" to "HRV todo el día", "ScreenLightTime" to "Tiempo de pantalla",
        "Ecg" to "Electrocardiograma (ECG)", "PrecisionSleep" to "Sueño de precisión", "LowPower" to "Ahorro de energía",
        "WeatherFunction" to "Clima", "FindDeviceByPhone" to "Buscar reloj", "Agps" to "GPS asistido",
        "TemperatureFunction" to "Temperatura corporal", "BloodGlucose" to "Glucosa (estimación)", "ContactFunction" to "Contactos",
        "BloodComponent" to "Componentes de la sangre", "BodyComponent" to "Composición corporal", "HealthRemind" to "Recordatorios de salud",
        "WorldClock" to "Reloj mundial", "Stress" to "Estrés", "Wallet" to "Cartera / QR", "AutoMeasure" to "Medición automática",
        "TemperatureAlarm" to "Alarma de temperatura", "GameSetting" to "Juegos", "AiQA" to "Asistente IA",
        "AiDial" to "Esferas con IA", "VideoDial" to "Esferas de vídeo", "PhotoAlbum" to "Álbum de fotos",
        "DistanceCalorieGoal" to "Metas de distancia y calorías", "Met" to "MET", "GSR" to "Respuesta galvánica (piel)",
        "Barometer" to "Barómetro", "Emotion" to "Estado de ánimo", "Motor" to "Fuerza de vibración",
        "WearHand" to "Mano en la que lo llevas", "RemindEvent" to "Recordatorios de eventos", "SportStatus" to "Estado deportivo",
        "TextImagePush" to "Imágenes en avisos", "Postcard" to "Postales", "HealthAssessment" to "Evaluación de salud",
        "MiniCheckup" to "Mini chequeo", "SafetyProtection" to "Protección de seguridad", "HidFuction" to "Control remoto (HID)",
        "Spo2HBreathBreak" to "Pausas respiratorias (apnea)", "WeChatSport" to "WeChat Sport",
    )

    fun switchLabel(key: String): String = switches[key] ?: key
    fun featureLabel(key: String): String = features[key] ?: key
}
