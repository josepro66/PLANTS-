package com.relojv45.app.service

import android.app.Notification
import android.content.ComponentName
import android.content.pm.PackageManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.relojv45.app.data.Prefs
import com.relojv45.app.watch.AppMapping
import com.relojv45.app.watch.WatchManager
import java.util.Calendar

/**
 * Recibe todas las notificaciones del telefono y reenvia al reloj las de las
 * apps que tengas activadas. Sustituye a las notificaciones de HBand.
 */
class NotificationForwarder : NotificationListenerService() {

    private var lastKey = ""
    private var lastTime = 0L

    private var controller: MediaController? = null
    private var sessionsListener: MediaSessionManager.OnActiveSessionsChangedListener? = null

    private val mediaCallback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = pushTrack()
        override fun onPlaybackStateChanged(state: PlaybackState?) = pushTrack()
    }

    override fun onListenerConnected() {
        WatchManager.ensureConnected()
        // Musica: muestra en el reloj la cancion que suena en el telefono
        runCatching {
            val msm = getSystemService(MediaSessionManager::class.java) ?: return@runCatching
            val me = ComponentName(this, NotificationForwarder::class.java)
            val l = MediaSessionManager.OnActiveSessionsChangedListener { list -> attach(list?.firstOrNull()) }
            sessionsListener = l
            msm.addOnActiveSessionsChangedListener(l, me)
            attach(msm.getActiveSessions(me).firstOrNull())
        }.onFailure { WatchManager.log("Sin acceso a la música: ${it.message}") }
    }

    override fun onListenerDisconnected() {
        controller?.unregisterCallback(mediaCallback)
        controller = null
        sessionsListener?.let { l -> runCatching { getSystemService(MediaSessionManager::class.java)?.removeOnActiveSessionsChangedListener(l) } }
        sessionsListener = null
    }

    private fun attach(c: MediaController?) {
        if (c?.sessionToken == controller?.sessionToken) return
        controller?.unregisterCallback(mediaCallback)
        controller = c
        c?.registerCallback(mediaCallback)
        pushTrack()
    }

    private fun pushTrack() {
        val c = controller ?: return
        val md = c.metadata ?: return
        val title = md.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
        if (title.isBlank()) return
        val playing = c.playbackState?.state == PlaybackState.STATE_PLAYING
        WatchManager.sendMusicInfo(
            md.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty(),
            title,
            md.getString(MediaMetadata.METADATA_KEY_ALBUM).orEmpty(),
            MediaBridge.volumePercent(this),
            playing,
        )
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val pkg = sbn.packageName ?: return
        if (pkg == packageName) return
        val n = sbn.notification ?: return
        val isCall = n.category == Notification.CATEGORY_CALL

        // Ignora resumenes de grupo y notificaciones permanentes (musica, descargas…), salvo llamadas
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        if (sbn.isOngoing && !isCall) return

        val label = appLabel(pkg)
        Prefs.rememberApp(pkg, label)

        if (!Prefs.forwardEnabled || !Prefs.isAppForwarded(pkg)) return
        if (Prefs.quietEnabled && inQuietHours() && !isCall) return

        val extras = n.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty().ifEmpty { label }
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString()?.trim().orEmpty()
        if (text.isEmpty() && !isCall) return

        // Evita duplicados (muchas apps actualizan la misma notificacion varias veces)
        val key = "$pkg|$title|$text"
        val now = System.currentTimeMillis()
        if (key == lastKey && now - lastTime < 10_000) return
        lastKey = key
        lastTime = now

        WatchManager.ensureConnected()
        if (!WatchManager.isConnected) return

        val type = AppMapping.typeFor(pkg, isCall)
        val shownTitle = if (type == com.veepoo.protocol.model.enums.ESocailMsg.OTHER && title != label) "$label: $title" else title
        WatchManager.forwardNotification(type, shownTitle.take(60), text.take(220))
    }

    private fun appLabel(pkg: String): String = try {
        val pm = packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        pkg
    }

    private fun inQuietHours(): Boolean {
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val start = Prefs.quietStartHour
        val end = Prefs.quietEndHour
        return if (start <= end) h in start until end else h >= start || h < end
    }
}
