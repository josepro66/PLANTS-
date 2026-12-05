package com.relojv45.app.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.relojv45.app.R
import com.relojv45.app.data.Prefs
import com.relojv45.app.ui.MainActivity
import com.relojv45.app.watch.WatchManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Avisos en el telefono: reloj olvidado (antiperdida) y bateria baja del reloj. */
object PhoneAlerts {
    private const val CHANNEL = "alertas"
    private const val ID_LOST = 46
    private const val ID_BATTERY = 47
    private const val ANTI_LOSS_DELAY = 3 * 60_000L

    private val handler = Handler(Looper.getMainLooper())
    private var pending: Runnable? = null

    /** Si el reloj no vuelve a conectar en 3 minutos, avisa (puede que lo hayas dejado atras). */
    fun scheduleAntiLoss(context: Context) {
        if (!Prefs.antiLossEnabled) return
        cancelAntiLoss(context)
        val app = context.applicationContext
        val r = Runnable {
            if (!WatchManager.isConnected && Prefs.mac != null) {
                notify(app, ID_LOST, "¿Te olvidaste el reloj?", "${Prefs.deviceName.ifBlank { "El reloj" }} lleva 3 minutos sin conexión.", high = true)
                WatchManager.log("Aviso antipérdida mostrado")
            }
        }
        pending = r
        handler.postDelayed(r, ANTI_LOSS_DELAY)
    }

    fun cancelAntiLoss(context: Context) {
        pending?.let { handler.removeCallbacks(it) }
        pending = null
        context.getSystemService(NotificationManager::class.java)?.cancel(ID_LOST)
    }

    fun checkLowBattery(context: Context, percent: Int) {
        if (!Prefs.lowBatteryAlert || percent !in 0..15) return
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        if (Prefs.lowBatteryNotifiedDay == day) return
        Prefs.lowBatteryNotifiedDay = day
        notify(context.applicationContext, ID_BATTERY, "Batería del reloj baja", "Queda un $percent %. Ponlo a cargar.", high = false)
    }

    private fun notify(context: Context, id: Int, title: String, text: String, high: Boolean) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            android.os.Build.VERSION.SDK_INT >= 33
        ) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Alertas del reloj", NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(
            context, id, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(open)
            .setPriority(if (high) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .build()
        nm.notify(id, n)
    }
}
