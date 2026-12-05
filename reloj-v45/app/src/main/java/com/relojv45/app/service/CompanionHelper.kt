package com.relojv45.app.service

import android.annotation.SuppressLint
import android.bluetooth.le.ScanFilter
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothLeDeviceFilter
import android.companion.CompanionDeviceManager
import android.content.Context
import android.content.IntentSender
import android.os.Build
import androidx.annotation.RequiresApi
import com.relojv45.app.data.Prefs
import com.relojv45.app.watch.WatchManager

/** Vincula el reloj como "dispositivo complementario" (como hacen las apps de Samsung, Xiaomi o Garmin). */
object CompanionHelper {
    fun supported(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.packageManager.hasSystemFeature("android.software.companion_device_setup")

    private fun cdm(context: Context) = context.getSystemService(CompanionDeviceManager::class.java)

    /** Comprueba si ya hay una asociacion con el reloj guardado. */
    fun isAssociated(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        val mac = Prefs.mac?.uppercase() ?: return false
        val found = runCatching {
            cdm(context)?.myAssociations?.any { it.deviceMacAddress?.toString()?.uppercase() == mac } == true
        }.getOrDefault(false)
        Prefs.companionAssociated = found
        return found
    }

    /**
     * Pide al sistema la asociacion. El reloj debe estar desconectado (anunciandose) para que Android lo encuentre.
     * [onPending] recibe el dialogo del sistema que hay que lanzar desde la Activity.
     */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun associate(context: Context, onPending: (IntentSender) -> Unit, onResult: (Boolean, String) -> Unit) {
        val mac = Prefs.mac ?: return onResult(false, "No hay reloj guardado")
        val manager = cdm(context) ?: return onResult(false, "Este teléfono no lo admite")
        WatchManager.pauseForPairing()
        val filter = BluetoothLeDeviceFilter.Builder()
            .setScanFilter(ScanFilter.Builder().setDeviceAddress(mac.uppercase()).build())
            .build()
        val request = AssociationRequest.Builder()
            .addDeviceFilter(filter)
            .setSingleDevice(true)
            .build()
        manager.associate(request, context.mainExecutor, object : CompanionDeviceManager.Callback() {
            override fun onAssociationPending(intentSender: IntentSender) = onPending(intentSender)

            override fun onAssociationCreated(associationInfo: AssociationInfo) {
                Prefs.companionAssociated = true
                startObserving(context)
                WatchManager.log("Reloj vinculado como dispositivo complementario")
                WatchManager.ensureConnected()
                onResult(true, "Vinculado ✓")
            }

            override fun onFailure(error: CharSequence?) {
                WatchManager.log("Vinculación complementaria fallida: $error")
                WatchManager.ensureConnected()
                onResult(false, error?.toString() ?: "Error")
            }
        })
    }

    /** Pide a Android que despierte la app cuando el reloj aparezca cerca. */
    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    fun startObserving(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val mac = Prefs.mac?.uppercase() ?: return
        runCatching { cdm(context)?.startObservingDevicePresence(mac) }
            .onFailure { WatchManager.log("No se pudo vigilar la presencia del reloj: ${it.message}") }
    }
}
