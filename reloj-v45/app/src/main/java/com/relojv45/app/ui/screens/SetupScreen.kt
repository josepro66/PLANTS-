package com.relojv45.app.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.relojv45.app.BuildConfig
import com.relojv45.app.data.Prefs
import com.relojv45.app.service.CallControl
import com.relojv45.app.service.City
import com.relojv45.app.service.CompanionHelper
import com.relojv45.app.service.HealthSync
import com.relojv45.app.service.Weather
import com.relojv45.app.ui.Ambar
import com.relojv45.app.ui.Hint
import com.relojv45.app.ui.Section
import com.relojv45.app.ui.Verde
import com.relojv45.app.watch.Conn
import com.relojv45.app.watch.WatchManager
import kotlinx.coroutines.launch

private class Step(
    val title: String,
    val help: String,
    val done: Boolean,
    val button: String,
    val optional: Boolean = false,
    val action: () -> Unit,
)

/** Abre la pantalla de "Inicio automatico" de Xiaomi/HyperOS (o los ajustes de la app si no existe). */
private fun openAutostart(context: Context) {
    val miui = Intent().setComponent(
        ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
    )
    val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
    runCatching { context.startActivity(miui) }.onFailure { runCatching { context.startActivity(fallback) } }
}

private fun openNotificationAccess(context: Context) {
    val detail = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
            Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
            ComponentName(context, "com.relojv45.app.service.NotificationForwarder").flattenToString(),
        )
    } else {
        null
    }
    runCatching { context.startActivity(detail ?: Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        .onFailure { runCatching { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) } }
}

/**
 * Asistente "Configurar todo": hace solo lo que puede (ajustes del reloj, clima, tareas)
 * y para lo que exige el sistema abre la pantalla exacta para que solo haya que pulsar "Permitir".
 */
@SuppressLint("BatteryLife")
@Composable
fun SetupScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val conn by WatchManager.conn.collectAsState()
    val connected = conn == Conn.CONECTADO

    // Se recalcula todo al volver de cada pantalla del sistema
    var tick by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }

    var healthOk by remember { mutableStateOf(false) }
    val healthAvailable = remember { HealthSync.available(context) }
    LaunchedEffect(tick) { if (healthAvailable) healthOk = HealthSync.hasPermissions(context) }

    var watchMsg by remember { mutableStateOf("") }
    var companionMsg by remember { mutableStateOf("") }
    var cityQuery by remember { mutableStateOf("") }
    var cities by remember { mutableStateOf<List<City>>(emptyList()) }
    var weatherMsg by remember { mutableStateOf("") }

    val companionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        if (r.resultCode != Activity.RESULT_OK) {
            companionMsg = "Cancelado. Puedes reintentarlo."
            WatchManager.ensureConnected()
        }
        tick++
    }
    val callLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        Prefs.callControlEnabled = ok
        tick++
    }
    val healthLauncher = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { set ->
        healthOk = set.containsAll(HealthSync.PERMISSIONS)
        Prefs.healthConnectEnabled = healthOk
        tick++
    }

    // Lectura de "tick" para que la lista se recalcule al volver
    @Suppress("UNUSED_VARIABLE") val t = tick
    val pm = context.getSystemService(PowerManager::class.java)

    val steps = buildList {
        if (hbandInstalled(context)) {
            add(Step("Desinstalar HBand", "Le quita la conexión al reloj aunque no la abras.", false, "Desinstalar") {
                context.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:$HBAND")))
            })
        }
        add(Step(
            "Batería sin restricciones", "Elige \"Permitir\" en la ventana que aparece.",
            pm?.isIgnoringBatteryOptimizations(context.packageName) == true, "Abrir",
        ) {
            context.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}")))
        })
        add(Step(
            "Inicio automático", "Busca \"Reloj V45\" en la lista y actívalo. Luego vuelve atrás.",
            Prefs.autostartVisited, "Abrir",
        ) {
            Prefs.autostartVisited = true
            openAutostart(context)
        })
        if (BuildConfig.REENVIO_AVISOS) {
            add(Step(
                "Acceso a notificaciones", "Activa el interruptor de \"Reloj V45\" y confirma.",
                listenerEnabled(context), "Abrir",
            ) { openNotificationAccess(context) })
        }
        if (CompanionHelper.supported(context)) {
            add(Step(
                "Vincular como reloj del sistema",
                "Ten la ubicación activada. Toca tu reloj en la ventana y \"Permitir\". " +
                    "El reloj se desconecta unos segundos." + if (companionMsg.isNotEmpty()) "\n$companionMsg" else "",
                CompanionHelper.isAssociated(context), "Vincular",
            ) {
                companionMsg = "Buscando el reloj…"
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    CompanionHelper.associate(
                        context,
                        onPending = { companionLauncher.launch(IntentSenderRequest.Builder(it).build()) },
                        onResult = { ok, msg -> companionMsg = msg; if (ok) tick++ },
                    )
                }
            })
        }
        add(Step(
            "Ajustes del reloj",
            "Perfil, español, girar muñeca, aviso de sedentarismo (9 a 18 h), alarma de pulso (45–120) y todos los tipos de aviso." +
                if (watchMsg.isNotEmpty()) "\n$watchMsg" else if (!connected) "\nEspera a que el reloj esté conectado." else "",
            Prefs.watchConfigured, "Configurar",
        ) {
            if (!connected) {
                watchMsg = "El reloj no está conectado todavía."
                WatchManager.ensureConnected()
            } else {
                watchMsg = "Configurando el reloj…"
                scope.launch {
                    val n = WatchManager.autoConfigure()
                    Prefs.watchConfigured = n >= 3
                    watchMsg = if (n >= 3) "Hecho: $n de 5 ajustes ✓" else "El reloj solo aceptó $n de 5. Reintenta."
                    tick++
                }
            }
        })
        add(Step(
            "Colgar y contestar desde el reloj", "Pulsa \"Permitir\".",
            CallControl.hasPermission(context) && Prefs.callControlEnabled, "Permitir", optional = true,
        ) {
            if (CallControl.hasPermission(context)) {
                Prefs.callControlEnabled = true
                tick++
            } else {
                callLauncher.launch(Manifest.permission.ANSWER_PHONE_CALLS)
            }
        })
        if (healthAvailable) {
            add(Step(
                "Health Connect (Google Fit…)", "Pulsa \"Permitir todo\".",
                healthOk && Prefs.healthConnectEnabled, "Permitir", optional = true,
            ) {
                if (healthOk) {
                    Prefs.healthConnectEnabled = true
                    tick++
                } else {
                    healthLauncher.launch(HealthSync.PERMISSIONS)
                }
            })
        }
        add(Step(
            "Candado en Recientes",
            "Abre las apps recientes, mantén pulsada la tarjeta de Reloj V45 y toca el candado 🔒. Luego pulsa \"Ya lo hice\".",
            Prefs.recentsLocked, "Ya lo hice",
        ) {
            Prefs.recentsLocked = true
            tick++
        })
    }

    val pending = steps.filterNot { it.done }
    val weatherDone = Prefs.weatherCity.isNotBlank()

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Configurar todo", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Hint(
            "La app hace sola todo lo que puede. Lo que Android solo permite al usuario se abre directamente: " +
                "tú solo pulsas \"Permitir\" y vuelves. Hechos: ${steps.size - pending.size + (if (weatherDone) 1 else 0)} de ${steps.size + 1}",
        )

        pending.firstOrNull()?.let { next ->
            Button(onClick = next.action, modifier = Modifier.fillMaxWidth()) { Text("Siguiente: ${next.title}") }
        }

        steps.forEach { s ->
            Section((if (s.done) "✓ " else "") + s.title + if (s.optional && !s.done) " (opcional)" else "") {
                if (!s.done) {
                    Hint(s.help)
                    OutlinedButton(onClick = s.action, modifier = Modifier.fillMaxWidth()) { Text(s.button) }
                } else {
                    Text("Listo", color = Verde)
                }
            }
        }

        Section((if (weatherDone) "✓ " else "") + "Clima en el reloj") {
            if (weatherDone) {
                Text("Ciudad: ${Prefs.weatherCity}", color = Verde)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(cityQuery, { cityQuery = it.take(40) }, label = { Text("Tu ciudad") }, singleLine = true, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Button(onClick = {
                    weatherMsg = "Buscando…"
                    scope.launch {
                        cities = runCatching { Weather.searchCity(cityQuery) }.getOrDefault(emptyList())
                        weatherMsg = if (cities.isEmpty()) "No se encontró (¿hay internet?)" else ""
                    }
                }, enabled = cityQuery.isNotBlank()) { Text("Buscar") }
            }
            cities.forEach { c ->
                TextButton(onClick = {
                    Prefs.weatherCity = c.name
                    Prefs.weatherLat = c.lat
                    Prefs.weatherLon = c.lon
                    Prefs.weatherEnabled = true
                    Prefs.weatherLastSent = 0L
                    cities = emptyList()
                    weatherMsg = "Enviando al reloj…"
                    scope.launch {
                        weatherMsg = if (Weather.update(force = true)) "Enviado ✓" else "Guardado. Se enviará cuando el reloj esté conectado."
                        tick++
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text("${c.name} — ${c.detail}") }
            }
            if (weatherMsg.isNotEmpty()) Hint(weatherMsg)
        }

        if (pending.isEmpty() && weatherDone) {
            Text("¡Todo listo! 🎉", color = Verde, style = MaterialTheme.typography.titleLarge)
        } else if (pending.isNotEmpty()) {
            Hint("Pendiente: " + pending.joinToString(", ") { it.title }, )
        }
        Button(onClick = onClose, modifier = Modifier.fillMaxWidth()) {
            Text(if (pending.isEmpty()) "Terminar" else "Terminar más tarde")
        }
        if (!connected) Text("Reloj: ${conn.label}", color = Ambar)
    }
}
