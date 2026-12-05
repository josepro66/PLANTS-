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
}
