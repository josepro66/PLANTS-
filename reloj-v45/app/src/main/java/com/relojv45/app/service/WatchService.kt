package com.relojv45.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.relojv45.app.R
import com.relojv45.app.data.Prefs
import com.relojv45.app.ui.MainActivity
import com.relojv45.app.watch.Conn
import com.relojv45.app.watch.WatchManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Servicio en primer plano: mantiene la app viva para que el reloj siga
 * conectado (y reciba avisos) con la pantalla apagada. Tambien refresca
 * bateria y pasos cada 15 minutos.
 */
class WatchService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        } else {
            0
        }
        try {
            ServiceCompat.startForeground(this, NOTIF_ID, build(Conn.DESCONECTADO, null), type)
        } catch (e: Exception) {
            WatchManager.log("No se pudo iniciar el servicio: ${e.message}")
            stopSelf()
            return
        }
        WatchManager.ensureConnected()
        if (Prefs.companionAssociated) CompanionHelper.startObserving(this)

        scope.launch {
            combine(WatchManager.conn, WatchManager.battery) { c, b -> c to b }.collect { (c, b) ->
                getSystemService(NotificationManager::class.java).notify(NOTIF_ID, build(c, b))
            }
        }
        scope.launch {
            // Estudiar chino: revisa cada minuto si toca mandar palabra o cambiar la esfera
            while (isActive) {
                delay(60_000L)
                runCatching { Chinese.tick(applicationContext) }
            }
        }
        scope.launch {
            while (isActive) {
                delay(15 * 60_000L)
                if (WatchManager.isConnected) {
                    WatchManager.refresh()
                    AutoTasks.tick()
                } else {
                    WatchManager.ensureConnected()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (Prefs.mac == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        WatchManager.ensureConnected()
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun createChannel() {
        val ch = NotificationChannel(CHANNEL, "Conexión con el reloj", NotificationManager.IMPORTANCE_MIN)
        ch.setShowBadge(false)
        getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
    }

    private fun build(conn: Conn, battery: String?): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val text = buildString {
            append(conn.label)
            if (conn == Conn.CONECTADO && battery != null) append(" · batería $battery")
        }
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(Prefs.deviceName.ifBlank { "Reloj V45" })
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(open)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()
    }

    companion object {
        private const val CHANNEL = "conexion"
        private const val NOTIF_ID = 45

        fun start(context: Context) {
            if (Prefs.mac == null) return
            try {
                context.startForegroundService(Intent(context, WatchService::class.java))
            } catch (e: Exception) {
                WatchManager.log("No se pudo arrancar el servicio en segundo plano: ${e.message}")
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, WatchService::class.java))
        }
    }
}
