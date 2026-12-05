package com.relojv45.app.ui.screens

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.relojv45.app.BuildConfig
import com.relojv45.app.data.Prefs
import com.relojv45.app.service.NotificationForwarder
import com.relojv45.app.ui.Hint
import com.relojv45.app.ui.NumberField
import com.relojv45.app.ui.Rojo
import com.relojv45.app.ui.Section
import com.relojv45.app.ui.SwitchRow
import com.relojv45.app.ui.Verde
import com.relojv45.app.watch.Conn
import com.relojv45.app.watch.WatchManager

internal fun listenerEnabled(context: Context): Boolean {
    val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: return false
    val me = ComponentName(context, NotificationForwarder::class.java).flattenToString()
    return flat.split(":").any { it == me }
}

@Composable
fun NotificationsScreen() {
    val context = LocalContext.current
    val conn by WatchManager.conn.collectAsState()
    val forwarded by WatchManager.forwardedCount.collectAsState()
    val connected = conn == Conn.CONECTADO

    // Se vuelve a comprobar el permiso al volver de los ajustes del sistema
    var access by remember { mutableStateOf(listenerEnabled(context)) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) access = listenerEnabled(context) }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }

    var forwardOn by remember { mutableStateOf(Prefs.forwardEnabled) }
    var newApps by remember { mutableStateOf(Prefs.forwardNewApps) }
    var quiet by remember { mutableStateOf(Prefs.quietEnabled) }
    var quietStart by remember { mutableIntStateOf(Prefs.quietStartHour) }
    var quietEnd by remember { mutableIntStateOf(Prefs.quietEndHour) }
    var msgTitle by remember { mutableStateOf("") }
    var msgText by remember { mutableStateOf("") }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Avisos en el reloj", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)

        if (BuildConfig.REENVIO_AVISOS) {
            Section("Acceso a notificaciones") {
                if (access) {
                    Text("Activado ✓", color = Verde)
                    Hint("La app ve las notificaciones del teléfono y reenvía al reloj las que elijas. Reenviadas en esta sesión: $forwarded")
                } else {
                    Text("Desactivado", color = Rojo)
                    Hint("Sin este permiso no llegan avisos al reloj. En la lista, activa \"Reloj V45\".")
                }
                Button(
                    onClick = { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (access) "Revisar permiso" else "Dar acceso a notificaciones") }
            }

            Section("Reenvío") {
                SwitchRow("Reenviar notificaciones al reloj", forwardOn) { forwardOn = it; Prefs.forwardEnabled = it }
                SwitchRow("Reenviar también apps nuevas", newApps) { newApps = it; Prefs.forwardNewApps = it }
                Hint("Si lo desactivas, solo llegarán las apps que actives abajo.")
                OutlinedButton(
                    onClick = { WatchManager.enableAllWatchNotifications() },
                    enabled = connected,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Activar en el reloj todos los tipos de aviso") }
                Hint("Hazlo una vez: el reloj tiene sus propios interruptores por app y descarta lo que tenga apagado.")
            }

            Section("No molestar") {
                SwitchRow("Silenciar avisos por la noche", quiet) { quiet = it; Prefs.quietEnabled = it }
                Row(Modifier.fillMaxWidth()) {
                    NumberField("Desde (hora)", quietStart, Modifier.weight(1f)) {
                        quietStart = it.coerceIn(0, 23); Prefs.quietStartHour = quietStart
                    }
                    Spacer(Modifier.width(8.dp))
                    NumberField("Hasta (hora)", quietEnd, Modifier.weight(1f)) {
                        quietEnd = it.coerceIn(0, 23); Prefs.quietEndHour = quietEnd
                    }
                }
                Hint("Las llamadas siempre se avisan.")
            }

        } else {
            Section("Versión lite") {
                Hint(
                    "Esta versión no lee las notificaciones del teléfono, para que Google Play Protect " +
                        "permita instalarla. Puedes mandar mensajes al reloj desde aquí. " +
                        "Para reenviar WhatsApp, llamadas y demás, instala la versión \"completo\".",
                )
            }
        }

        Section("Enviar un mensaje al reloj") {
            OutlinedTextField(msgTitle, { msgTitle = it.take(40) }, label = { Text("Título") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(msgText, { msgText = it.take(200) }, label = { Text("Mensaje") }, modifier = Modifier.fillMaxWidth())
            Button(
                onClick = {
                    WatchManager.sendTextAsync(msgTitle.ifBlank { "Reloj V45" }, msgText.ifBlank { "Mensaje de prueba ✓" })
                    msgText = ""
                },
                enabled = connected,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Enviar") }
        }

        if (BuildConfig.REENVIO_AVISOS) AppsSection()
    }
}

@Composable
private fun AppsSection() {
    val apps = remember { Prefs.seenApps().toList().sortedBy { it.second.lowercase() } }
    val states = remember { mutableStateMapOf<String, Boolean>().apply { apps.forEach { (pkg, _) -> put(pkg, Prefs.isAppForwarded(pkg)) } } }
    Section("Apps") {
        if (apps.isEmpty()) {
            Hint("Aquí aparecerán las apps a medida que te lleguen notificaciones.")
        }
        apps.forEach { (pkg, label) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(label)
                    Hint(pkg)
                }
                Switch(checked = states[pkg] == true, onCheckedChange = {
                    states[pkg] = it
                    Prefs.setAppForward(pkg, it)
                })
            }
        }
    }
}
