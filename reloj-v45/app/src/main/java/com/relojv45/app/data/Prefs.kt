package com.relojv45.app.data

import android.content.Context
import android.content.SharedPreferences

/** Ajustes persistentes de la app (reloj vinculado, perfil, reenvio de avisos). */
object Prefs {
    private lateinit var sp: SharedPreferences

    fun init(context: Context) {
        sp = context.getSharedPreferences("reloj_v45", Context.MODE_PRIVATE)
    }

    // --- Reloj vinculado ---
    var mac: String?
        get() = sp.getString("mac", null)
        set(v) = sp.edit().putString("mac", v).apply()
    var deviceName: String
        get() = sp.getString("nombre", "") ?: ""
        set(v) = sp.edit().putString("nombre", v).apply()
    var password: String
        get() = sp.getString("pwd", "0000") ?: "0000"
        set(v) = sp.edit().putString("pwd", v).apply()

    fun forgetDevice() {
        sp.edit().remove("mac").remove("nombre").apply()
    }

    // --- Perfil ---
    var isMan: Boolean
        get() = sp.getBoolean("hombre", true)
        set(v) = sp.edit().putBoolean("hombre", v).apply()
    var age: Int
        get() = sp.getInt("edad", 30)
        set(v) = sp.edit().putInt("edad", v).apply()
    var heightCm: Int
        get() = sp.getInt("altura", 170)
        set(v) = sp.edit().putInt("altura", v).apply()
    var weightKg: Int
        get() = sp.getInt("peso", 70)
        set(v) = sp.edit().putInt("peso", v).apply()
    var stepGoal: Int
        get() = sp.getInt("meta_pasos", 8000)
        set(v) = sp.edit().putInt("meta_pasos", v).apply()
    var sleepGoalMin: Int
        get() = sp.getInt("meta_sueno", 480)
        set(v) = sp.edit().putInt("meta_sueno", v).apply()

    // --- Reenvio de notificaciones ---
    var forwardEnabled: Boolean
        get() = sp.getBoolean("reenviar", true)
        set(v) = sp.edit().putBoolean("reenviar", v).apply()

    /** Si es true, las apps nuevas se reenvian hasta que las desactives. */
    var forwardNewApps: Boolean
        get() = sp.getBoolean("reenviar_nuevas", true)
        set(v) = sp.edit().putBoolean("reenviar_nuevas", v).apply()

    var quietEnabled: Boolean
        get() = sp.getBoolean("silencio", false)
        set(v) = sp.edit().putBoolean("silencio", v).apply()
    var quietStartHour: Int
        get() = sp.getInt("silencio_ini", 23)
        set(v) = sp.edit().putInt("silencio_ini", v).apply()
    var quietEndHour: Int
        get() = sp.getInt("silencio_fin", 7)
        set(v) = sp.edit().putInt("silencio_fin", v).apply()

    /** Apps de las que se ha visto alguna notificacion: paquete -> nombre visible. */
    fun seenApps(): Map<String, String> =
        (sp.getStringSet("apps_vistas", emptySet()) ?: emptySet())
            .mapNotNull { entry ->
                val i = entry.indexOf('|')
                if (i <= 0) null else entry.substring(0, i) to entry.substring(i + 1)
            }
            .toMap()

    fun rememberApp(pkg: String, label: String) {
        val current = sp.getStringSet("apps_vistas", emptySet()) ?: emptySet()
        if (current.any { it.startsWith("$pkg|") }) return
        sp.edit().putStringSet("apps_vistas", current + "$pkg|$label").apply()
    }

    /** Estado explicito por app; null = sin decidir (se usa [forwardNewApps]). */
    fun appForwardState(pkg: String): Boolean? =
        if (sp.contains("app_$pkg")) sp.getBoolean("app_$pkg", true) else null

    fun setAppForward(pkg: String, enabled: Boolean) {
        sp.edit().putBoolean("app_$pkg", enabled).apply()
    }

    /** Apps que se reenvian siempre salvo que las apagues a mano (Claude incluido). */
    private val defaultOn = setOf("com.anthropic.claude")

    fun isAppForwarded(pkg: String): Boolean = appForwardState(pkg) ?: (pkg in defaultOn || forwardNewApps)

    // --- Clima ---
    var weatherEnabled: Boolean
        get() = sp.getBoolean("clima", false)
        set(v) = sp.edit().putBoolean("clima", v).apply()
    var weatherCity: String
        get() = sp.getString("clima_ciudad", "") ?: ""
        set(v) = sp.edit().putString("clima_ciudad", v).apply()
    var weatherLat: Double
        get() = sp.getString("clima_lat", "0")?.toDoubleOrNull() ?: 0.0
        set(v) = sp.edit().putString("clima_lat", v.toString()).apply()
    var weatherLon: Double
        get() = sp.getString("clima_lon", "0")?.toDoubleOrNull() ?: 0.0
        set(v) = sp.edit().putString("clima_lon", v.toString()).apply()
    var weatherLastSent: Long
        get() = sp.getLong("clima_ultimo", 0L)
        set(v) = sp.edit().putLong("clima_ultimo", v).apply()

    // --- Alertas del telefono ---
    var antiLossEnabled: Boolean
        get() = sp.getBoolean("antiperdida", true)
        set(v) = sp.edit().putBoolean("antiperdida", v).apply()
    var lowBatteryAlert: Boolean
        get() = sp.getBoolean("bateria_baja", true)
        set(v) = sp.edit().putBoolean("bateria_baja", v).apply()
    var lowBatteryNotifiedDay: String
        get() = sp.getString("bateria_baja_dia", "") ?: ""
        set(v) = sp.edit().putString("bateria_baja_dia", v).apply()

    // --- Sincronizacion automatica ---
    var autoSyncEnabled: Boolean
        get() = sp.getBoolean("auto_sync", true)
        set(v) = sp.edit().putBoolean("auto_sync", v).apply()
    var lastAutoSync: Long
        get() = sp.getLong("auto_sync_ultimo", 0L)
        set(v) = sp.edit().putLong("auto_sync_ultimo", v).apply()
    var healthConnectEnabled: Boolean
        get() = sp.getBoolean("health_connect", false)
        set(v) = sp.edit().putBoolean("health_connect", v).apply()
    var lastHealthExport: Long
        get() = sp.getLong("health_connect_ultimo", 0L)
        set(v) = sp.edit().putLong("health_connect_ultimo", v).apply()

    // --- Control desde el reloj ---
    var callControlEnabled: Boolean
        get() = sp.getBoolean("control_llamadas", false)
        set(v) = sp.edit().putBoolean("control_llamadas", v).apply()

    // --- Estabilidad de la conexion ---
    var companionAssociated: Boolean
        get() = sp.getBoolean("cdm", false)
        set(v) = sp.edit().putBoolean("cdm", v).apply()
    private fun dayKey() = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
    val disconnectsToday: Int
        get() = if (sp.getString("desc_dia", "") == dayKey()) sp.getInt("desc_n", 0) else 0
    fun countDisconnect() {
        val n = disconnectsToday + 1
        sp.edit().putString("desc_dia", dayKey()).putInt("desc_n", n).putLong("desc_ultima", System.currentTimeMillis()).apply()
    }
    val lastDisconnectAt: Long get() = sp.getLong("desc_ultima", 0L)
    var connectedSince: Long
        get() = sp.getLong("conectado_desde", 0L)
        set(v) = sp.edit().putLong("conectado_desde", v).apply()

    // --- Asistente de configuracion ---
    var setupDone: Boolean
        get() = sp.getBoolean("setup_hecho", false)
        set(v) = sp.edit().putBoolean("setup_hecho", v).apply()
    var autostartVisited: Boolean
        get() = sp.getBoolean("setup_autoinicio", false)
        set(v) = sp.edit().putBoolean("setup_autoinicio", v).apply()
    var recentsLocked: Boolean
        get() = sp.getBoolean("setup_candado", false)
        set(v) = sp.edit().putBoolean("setup_candado", v).apply()
    var watchConfigured: Boolean
        get() = sp.getBoolean("setup_reloj", false)
        set(v) = sp.edit().putBoolean("setup_reloj", v).apply()

    // --- Reloj: vibracion, esfera, resumen diario ---
    var motorLevel: Int
        get() = sp.getInt("vibracion", -1)
        set(v) = sp.edit().putInt("vibracion", v).apply()
    var watchFace: Int
        get() = sp.getInt("esfera", -1)
        set(v) = sp.edit().putInt("esfera", v).apply()
    var morningSummary: Boolean
        get() = sp.getBoolean("resumen_diario", true)
        set(v) = sp.edit().putBoolean("resumen_diario", v).apply()
    var morningSummaryDay: String
        get() = sp.getString("resumen_dia", "") ?: ""
        set(v) = sp.edit().putString("resumen_dia", v).apply()

    // --- Album de fotos para la esfera ---
    /** Cada cuantos minutos cambia la foto sola (0 = solo a mano). */
    var albumEveryMin: Int
        get() = sp.getInt("album_cada", 0)
        set(v) = sp.edit().putInt("album_cada", v).apply()
    var albumIndex: Int
        get() = sp.getInt("album_indice", -1)
        set(v) = sp.edit().putInt("album_indice", v).apply()
    var albumLastChange: Long
        get() = sp.getLong("album_ultimo", 0L)
        set(v) = sp.edit().putLong("album_ultimo", v).apply()
    var faceTimePos: String
        get() = sp.getString("esfera_pos", "CENTRO") ?: "CENTRO"
        set(v) = sp.edit().putString("esfera_pos", v).apply()
    var faceTimeColor: Int
        get() = sp.getInt("esfera_color", 0xFFFFFF)
        set(v) = sp.edit().putInt("esfera_color", v).apply()

    // --- Estudiar chino ---
    var chinoOn: Boolean
        get() = sp.getBoolean("chino_on", false)
        set(v) = sp.edit().putBoolean("chino_on", v).apply()
    var chinoEveryMin: Int
        get() = sp.getInt("chino_cada", 60)
        set(v) = sp.edit().putInt("chino_cada", v).apply()
    var chinoFrom: Int
        get() = sp.getInt("chino_desde", 8)
        set(v) = sp.edit().putInt("chino_desde", v).apply()
    var chinoTo: Int
        get() = sp.getInt("chino_hasta", 22)
        set(v) = sp.edit().putInt("chino_hasta", v).apply()
    var chinoLast: Long
        get() = sp.getLong("chino_ultimo", 0L)
        set(v) = sp.edit().putLong("chino_ultimo", v).apply()
    var chinoLastWord: Int
        get() = sp.getInt("chino_ultima_palabra", -1)
        set(v) = sp.edit().putInt("chino_ultima_palabra", v).apply()
    var chinoQuiz: Boolean
        get() = sp.getBoolean("chino_quiz", true)
        set(v) = sp.edit().putBoolean("chino_quiz", v).apply()
    var chinoToneNumbers: Boolean
        get() = sp.getBoolean("chino_numeros", false)
        set(v) = sp.edit().putBoolean("chino_numeros", v).apply()
    /** Cada cuantos minutos cambia la esfera de chino (0 = nunca, 1440 = cada manana). */
    var chinoFaceEveryMin: Int
        get() = sp.getInt("chino_esfera_cada", if (sp.getBoolean("chino_esfera", false)) 1440 else 0)
        set(v) = sp.edit().putInt("chino_esfera_cada", v).apply()
    val chinoFaceDaily: Boolean get() = chinoFaceEveryMin > 0
    var chinoFaceLast: Long
        get() = sp.getLong("chino_esfera_ultima", 0L)
        set(v) = sp.edit().putLong("chino_esfera_ultima", v).apply()
    var chinoFaceDay: String
        get() = sp.getString("chino_esfera_dia", "") ?: ""
        set(v) = sp.edit().putString("chino_esfera_dia", v).apply()
    /** Caja de repaso (0 = nueva/fallada ... 4 = dominada) de cada palabra. */
    fun chinoBox(i: Int): Int = sp.getInt("chino_caja_$i", 0)
    fun setChinoBox(i: Int, v: Int) = sp.edit().putInt("chino_caja_$i", v.coerceIn(0, 4)).apply()
    /** Mandar los caracteres chinos en los avisos (si el reloj no tiene letra china, mejor no). */
    var chinoHanziAvisos: Boolean
        get() = sp.getBoolean("chino_hanzi_avisos", true)
        set(v) = sp.edit().putBoolean("chino_hanzi_avisos", v).apply()
}
