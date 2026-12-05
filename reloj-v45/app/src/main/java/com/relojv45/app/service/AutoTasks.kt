package com.relojv45.app.service

import com.relojv45.app.data.Prefs
import com.relojv45.app.watch.WatchManager
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Tareas que se hacen solas: clima, sincronizacion del historial y exportacion a Health Connect. */
object AutoTasks {
    private val running = Mutex()
    private const val SYNC_EVERY = 3 * 3_600_000L

    suspend fun onConnected() = tick()

    suspend fun tick() {
        if (!WatchManager.isConnected) return
        if (!running.tryLock()) return
        try {
            Weather.update()
            morningSummary()
            runCatching { Chinese.tick(WatchManager.appContextForTasks()) }
            if (!Prefs.chinoFaceDaily) runCatching { com.relojv45.app.watch.Album.maybeRotate(WatchManager.appContextForTasks()) }
            if (Prefs.autoSyncEnabled && System.currentTimeMillis() - Prefs.lastAutoSync > SYNC_EVERY) {
                if (WatchManager.syncHistoryNow()) {
                    Prefs.lastAutoSync = System.currentTimeMillis()
                    if (Prefs.healthConnectEnabled) HealthSync.export(WatchManager.appContextForTasks())
                }
            }
        } finally {
            running.unlock()
        }
    }

    /** Una vez al dia, a partir de las 7:00, manda al reloj un resumen: sueno, pasos de ayer y clima. */
    private suspend fun morningSummary() {
        if (!Prefs.morningSummary) return
        val cal = java.util.Calendar.getInstance()
        if (cal.get(java.util.Calendar.HOUR_OF_DAY) !in 7..11) return
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        val today = fmt.format(cal.time)
        if (Prefs.morningSummaryDay == today) return
        WatchManager.syncHistoryNow()
        cal.add(java.util.Calendar.DAY_OF_MONTH, -1)
        val yesterday = fmt.format(cal.time)
        val days = com.relojv45.app.data.HistoryStore.loadAll()
        val sleep = days.firstOrNull { it.date == today }?.sleep
        val steps = days.firstOrNull { it.date == yesterday }?.totalSteps ?: 0
        val text = buildString {
            if (sleep != null && sleep.totalMin > 0) append("Dormiste ${sleep.totalMin / 60} h ${sleep.totalMin % 60} min. ")
            if (steps > 0) append("Ayer: $steps pasos. ")
            if (Prefs.weatherCity.isNotBlank()) append("El clima de hoy está en el reloj.")
        }.ifBlank { "Que tengas un gran día." }
        WatchManager.sendTextAsync("Buenos días ☀", text)
        Prefs.morningSummaryDay = today
    }
}
