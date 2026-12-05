package com.relojv45.app.service

import android.companion.CompanionDeviceService
import android.os.Build
import androidx.annotation.RequiresApi
import com.relojv45.app.watch.WatchManager

/**
 * Android llama aqui cuando el reloj vinculado como "dispositivo complementario"
 * aparece cerca. Asi la app se despierta sola aunque HyperOS la haya cerrado.
 */
@RequiresApi(Build.VERSION_CODES.S)
class CompanionService : CompanionDeviceService() {
    @Deprecated("Sustituido en Android 13, pero sigue llamandose en todas las versiones")
    override fun onDeviceAppeared(address: String) {
        WatchManager.log("Android detectó el reloj cerca")
        WatchService.start(this)
        WatchManager.ensureConnected()
    }

    @Deprecated("Sustituido en Android 13, pero sigue llamandose en todas las versiones")
    override fun onDeviceDisappeared(address: String) {
        WatchManager.log("Android dejó de ver el reloj")
    }
}
