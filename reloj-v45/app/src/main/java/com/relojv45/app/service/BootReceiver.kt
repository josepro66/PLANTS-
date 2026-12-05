package com.relojv45.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Reconecta con el reloj al encender el telefono o al actualizar la app. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            WatchService.start(context)
        }
    }
}
