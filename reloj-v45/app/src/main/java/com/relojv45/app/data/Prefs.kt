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

    fun isAppForwarded(pkg: String): Boolean = appForwardState(pkg) ?: forwardNewApps
}
