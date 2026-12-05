package com.relojv45.app.service

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.telecom.TelecomManager
import androidx.core.content.ContextCompat
import com.relojv45.app.data.Prefs
import com.relojv45.app.watch.WatchManager

/** Colgar, contestar o silenciar llamadas desde el reloj. */
object CallControl {
    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    fun reject(context: Context) {
        if (!usable(context)) return
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.P) return
        val ok = runCatching { context.getSystemService(TelecomManager::class.java)?.endCall() == true }.getOrDefault(false)
        if (!ok) WatchManager.log("No se pudo colgar la llamada")
    }

    @SuppressLint("MissingPermission")
    fun answer(context: Context) {
        if (!usable(context)) return
        runCatching { context.getSystemService(TelecomManager::class.java)?.acceptRingingCall() }
            .onFailure { WatchManager.log("No se pudo contestar: ${it.message}") }
    }

    @SuppressLint("MissingPermission")
    fun silence(context: Context) {
        val tm = context.getSystemService(TelecomManager::class.java)
        val ok = runCatching { tm?.silenceRinger(); true }.getOrDefault(false)
        if (!ok) {
            // Sin permiso: baja el volumen del tono de llamada temporalmente
            context.getSystemService(AudioManager::class.java)
                ?.adjustStreamVolume(AudioManager.STREAM_RING, AudioManager.ADJUST_MUTE, 0)
        }
    }

    private fun usable(context: Context): Boolean {
        if (!Prefs.callControlEnabled) {
            WatchManager.log("Control de llamadas desactivado en Ajustes")
            return false
        }
        if (!hasPermission(context)) {
            WatchManager.log("Falta el permiso para gestionar llamadas")
            return false
        }
        return true
    }
}
