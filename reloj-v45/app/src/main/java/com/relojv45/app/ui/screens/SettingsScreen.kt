package com.relojv45.app.ui.screens

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.relojv45.app.BuildConfig
import com.relojv45.app.data.Prefs
import com.relojv45.app.service.CompanionHelper
import com.relojv45.app.ui.Verde
import com.relojv45.app.ui.Hint
import com.relojv45.app.ui.NumberField
import com.relojv45.app.ui.Rojo
import com.relojv45.app.ui.Section
import com.relojv45.app.ui.SwitchRow
import com.relojv45.app.watch.Conn
import com.relojv45.app.watch.WatchManager

@SuppressLint("BatteryLife")
@Composable
fun SettingsScreen(onForget: () -> Unit) {
    val context = LocalContext.current
    val conn by WatchManager.conn.collectAsState()
    val info by WatchManager.info.collectAsState()
    val log by WatchManager.logLines.collectAsState()
    val connected = conn == Conn.CONECTADO

    var isMan by remember { mutableStateOf(Prefs.isMan) }
    var age by remember { mutableIntStateOf(Prefs.age) }
    var height by remember { mutableIntStateOf(Prefs.heightCm) }
    var weight by remember { mutableIntStateOf(Prefs.weightKg) }
    var steps by remember { mutableIntStateOf(Prefs.stepGoal) }

    var sedOn by remember { mutableStateOf(true) }
    var sedFrom by remember { mutableIntStateOf(9) }
    var sedTo by remember { mutableIntStateOf(18) }
    var sedEvery by remember { mutableIntStateOf(60) }

    var hrOn by remember { mutableStateOf(true) }
    var hrHigh by remember { mutableIntStateOf(120) }
    var hrLow by remember { mutableIntStateOf(45) }

    var confirmForget by remember { mutableStateOf(false) }
    var showLog by remember { mutableStateOf(false) }

    var antiLoss by remember { mutableStateOf(Prefs.antiLossEnabled) }
    var lowBat by remember { mutableStateOf(Prefs.lowBatteryAlert) }
    var companion by remember { mutableStateOf(CompanionHelper.isAssociated(context)) }
    var companionMsg by remember { mutableStateOf("") }
    val companionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        if (r.resultCode != android.app.Activity.RESULT_OK) {
            companionMsg = "Cancelado. Reconectando…"
            WatchManager.ensureConnected()
        }
    }

    val pm = context.getSystemService(PowerManager::class.java)
    val batteryFree = pm?.isIgnoringBatteryOptimizations(context.packageName) == true

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Ajustes", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)

        Section("Que no se desconecte (HyperOS)") {
            Hint("Xiaomi cierra las apps en segundo plano. Haz estos dos pasos una vez:")
            Button(
                onClick = {
                    context.startActivity(
                        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}")),
                    )
                },
                enabled = !batteryFree,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (batteryFree) "1. Batería sin restricciones ✓" else "1. Quitar restricción de batería") }
            OutlinedButton(
                onClick = {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")),
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("2. Abrir ajustes de la app (activa \"Inicio automático\")") }
            Hint("3. En Recientes, baja la tarjeta de Reloj V45 y toca el candado 🔒.")

            if (CompanionHelper.supported(context)) {
                if (companion) {
                    Text("4. Vinculado como reloj del sistema ✓", color = Verde)
                    Hint("Android despierta la app cuando el reloj está cerca y no la cierra en segundo plano.")
                } else {
                    Button(
                        onClick = {
                            companionMsg = "Buscando el reloj… (se desconecta un momento; ten la ubicación activada)"
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                CompanionHelper.associate(
                                    context,
                                    onPending = { companionLauncher.launch(IntentSenderRequest.Builder(it).build()) },
                                    onResult = { ok, msg ->
                                        companion = ok
                                        companionMsg = msg
                                    },
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("4. Vincular como reloj del sistema") }
                    Hint("Lo que hacen las apps oficiales de Xiaomi, Samsung o Garmin: Android trata el reloj como tuyo y no mata la conexión.")
                }
                if (companionMsg.isNotEmpty()) Hint(companionMsg)
            }
            Hint("Desconexiones hoy: ${Prefs.disconnectsToday}" +
                if (Prefs.lastDisconnectAt > 0) " · última a las " +
                    java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(Prefs.lastDisconnectAt)) else "")
        }

        Section("Alertas en el teléfono") {
            SwitchRow("Avisar si me dejo el reloj (3 min sin conexión)", antiLoss) { antiLoss = it; Prefs.antiLossEnabled = it }
            SwitchRow("Avisar si la batería del reloj baja del 15 %", lowBat) { lowBat = it; Prefs.lowBatteryAlert = it }
        }

        Section("Tu perfil") {
            Hint("Se usa para calcular calorías y distancia.")
            Row {
                FilterChip(selected = isMan, onClick = { isMan = true }, label = { Text("Hombre") })
                Spacer(Modifier.width(8.dp))
                FilterChip(selected = !isMan, onClick = { isMan = false }, label = { Text("Mujer") })
            }
            Row(Modifier.fillMaxWidth()) {
                NumberField("Edad", age, Modifier.weight(1f)) { age = it }
                Spacer(Modifier.width(8.dp))
                NumberField("Altura (cm)", height, Modifier.weight(1f)) { height = it }
                Spacer(Modifier.width(8.dp))
                NumberField("Peso (kg)", weight, Modifier.weight(1f)) { weight = it }
            }
            NumberField("Meta de pasos diaria", steps, Modifier.fillMaxWidth()) { steps = it }
            Button(
                onClick = {
                    Prefs.isMan = isMan
                    Prefs.age = age.coerceIn(5, 110)
                    Prefs.heightCm = height.coerceIn(80, 250)
                    Prefs.weightKg = weight.coerceIn(20, 250)
                    Prefs.stepGoal = steps.coerceIn(500, 50_000)
                    WatchManager.syncPersonInfoAsync()
                },
                enabled = connected,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Guardar y enviar al reloj") }
        }

        Section("Reloj") {
            Button(onClick = { WatchManager.setSpanish() }, enabled = connected, modifier = Modifier.fillMaxWidth()) {
                Text("Poner el reloj en español")
            }
            Row {
                OutlinedButton(onClick = { WatchManager.setWristRaise(true) }, enabled = connected, modifier = Modifier.weight(1f)) {
                    Text("Girar muñeca: sí")
                }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = { WatchManager.setWristRaise(false) }, enabled = connected, modifier = Modifier.weight(1f)) {
                    Text("Girar muñeca: no")
                }
            }
            Hint("\"Girar muñeca\" enciende la pantalla al levantar el brazo.")
        }

        Section("Aviso de sedentarismo") {
            SwitchRow("Vibrar si llevo mucho rato sentado", sedOn) { sedOn = it }
            Row(Modifier.fillMaxWidth()) {
                NumberField("Desde (h)", sedFrom, Modifier.weight(1f)) { sedFrom = it.coerceIn(0, 23) }
                Spacer(Modifier.width(8.dp))
                NumberField("Hasta (h)", sedTo, Modifier.weight(1f)) { sedTo = it.coerceIn(0, 23) }
                Spacer(Modifier.width(8.dp))
                NumberField("Cada (min)", sedEvery, Modifier.weight(1f)) { sedEvery = it }
            }
            Button(
                onClick = { WatchManager.setSedentary(sedOn, sedFrom, sedTo, sedEvery.coerceIn(30, 240)) },
                enabled = connected,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Guardar en el reloj") }
        }

        Section("Alarma de pulso") {
            SwitchRow("Avisar si el pulso sale del rango", hrOn) { hrOn = it }
            Row(Modifier.fillMaxWidth()) {
                NumberField("Máximo (lpm)", hrHigh, Modifier.weight(1f)) { hrHigh = it }
                Spacer(Modifier.width(8.dp))
                NumberField("Mínimo (lpm)", hrLow, Modifier.weight(1f)) { hrLow = it }
            }
            Button(
                onClick = { WatchManager.setHeartAlarm(hrOn, hrHigh.coerceIn(80, 220), hrLow.coerceIn(30, 80)) },
                enabled = connected,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Guardar en el reloj") }
        }

        Section("Conexión") {
            Text("${Prefs.deviceName}  ·  ${Prefs.mac ?: ""}")
            if (info.firmware.isNotBlank()) Hint("Firmware ${info.firmware} · guarda ${info.watchDays} días de datos")
            Row {
                OutlinedButton(
                    onClick = { if (connected) WatchManager.disconnect() else WatchManager.ensureConnected() },
                    modifier = Modifier.weight(1f),
                ) { Text(if (connected) "Desconectar" else "Conectar") }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = { confirmForget = true },
                    colors = ButtonDefaults.buttonColors(containerColor = Rojo),
                    modifier = Modifier.weight(1f),
                ) { Text("Olvidar reloj") }
            }
        }

        Section("Registro técnico") {
            Hint("Útil si algo falla: muestra lo que pasa entre la app y el reloj.")
            OutlinedButton(onClick = { showLog = !showLog }, modifier = Modifier.fillMaxWidth()) {
                Text(if (showLog) "Ocultar registro" else "Ver registro")
            }
            if (showLog) {
                Column {
                    log.take(80).forEach {
                        Text(it, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                OutlinedButton(
                    onClick = {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, log.joinToString("\n"))
                        }
                        context.startActivity(Intent.createChooser(send, "Compartir registro"))
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Compartir registro") }
            }
        }

        Hint("Reloj V45 ${BuildConfig.VERSION_NAME} · usa el SDK oficial de Veepoo (Apache-2.0)")
    }

    if (confirmForget) {
        AlertDialog(
            onDismissRequest = { confirmForget = false },
            title = { Text("¿Olvidar este reloj?") },
            text = { Text("Se desconectará y tendrás que buscarlo de nuevo. El historial guardado se conserva.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmForget = false
                    onForget()
                }) { Text("Olvidar") }
            },
            dismissButton = { TextButton(onClick = { confirmForget = false }) { Text("Cancelar") } },
        )
    }
}
