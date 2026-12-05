package com.relojv45.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import com.relojv45.app.data.Prefs
import com.relojv45.app.service.FindPhoneAlarm
import com.relojv45.app.ui.Ambar
import com.relojv45.app.ui.Hint
import com.relojv45.app.ui.Rojo
import com.relojv45.app.ui.Section
import com.relojv45.app.ui.Verde
import com.relojv45.app.watch.Conn
import com.relojv45.app.watch.WatchManager
import java.util.Locale

@Composable
fun HomeScreen(onSetup: () -> Unit = {}, onExtras: () -> Unit = {}) {
    val conn by WatchManager.conn.collectAsState()
    val battery by WatchManager.battery.collectAsState()
    val act by WatchManager.activity.collectAsState()
    val info by WatchManager.info.collectAsState()
    val ringing by FindPhoneAlarm.ringing.collectAsState()
    val context = LocalContext.current

    LaunchedEffect(conn) {
        if (conn == Conn.CONECTADO) WatchManager.refresh()
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Cabecera: nombre, estado y bateria
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(Prefs.deviceName.ifBlank { "Reloj V45" }, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val color = when (conn) {
                        Conn.CONECTADO -> Verde
                        Conn.DESCONECTADO -> Rojo
                        else -> Ambar
                    }
                    Surface(shape = CircleShape, color = color, modifier = Modifier.size(10.dp)) {}
                    Spacer(Modifier.width(6.dp))
                    Text(conn.label, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (info.firmware.isNotBlank()) Text("  ·  firmware ${info.firmware}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            battery?.let {
                Column(horizontalAlignment = Alignment.End) {
                    Text(it, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Hint("batería")
                }
            }
        }

        if (ringing) {
            Button(
                onClick = { FindPhoneAlarm.stop(context) },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Rojo),
            ) { Text("Detener alarma del teléfono") }
        }

        if (!Prefs.setupDone || !Prefs.watchConfigured) {
            Button(onClick = onSetup, modifier = Modifier.fillMaxWidth()) { Text("⚙ Configurar todo automáticamente") }
        }

        if (hbandInstalled(context)) {
            Section("⚠️ HBand sigue instalada") {
                Hint(
                    "Es la causa nº 1 de desconexiones: HBand se queda en segundo plano y le quita el reloj a esta app. " +
                        "Desinstálala (tus datos ya se guardan aquí).",
                )
                Button(
                    onClick = { context.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:$HBAND"))) },
                    colors = ButtonDefaults.buttonColors(containerColor = Rojo),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Desinstalar HBand") }
            }
        }

        if (conn == Conn.DESCONECTADO) {
            Section("Sin conexión") {
                Hint("Asegúrate de que HBand esté cerrada y el Bluetooth encendido. La app reintenta sola cada pocos segundos.")
                Button(onClick = { WatchManager.ensureConnected() }, modifier = Modifier.fillMaxWidth()) { Text("Reconectar ahora") }
            }
        }

        // Actividad de hoy
        Section("Hoy") {
            Text(
                String.format(Locale.getDefault(), "%,d", act.steps),
                fontSize = 48.sp,
                fontWeight = FontWeight.Bold,
                color = Verde,
            )
            val goal = Prefs.stepGoal.coerceAtLeast(1)
            LinearProgressIndicator(
                progress = { (act.steps.toFloat() / goal).coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp),
                color = Verde,
                trackColor = Color(0x223DDC84),
            )
            Hint("pasos de una meta de ${String.format(Locale.getDefault(), "%,d", goal)}")
            Row(Modifier.fillMaxWidth()) {
                Stat("Distancia", String.format(Locale.getDefault(), "%.2f km", act.km), Modifier.weight(1f))
                Stat("Calorías", String.format(Locale.getDefault(), "%.0f kcal", act.kcal), Modifier.weight(1f))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (act.updatedAt.isNotEmpty()) Hint("Actualizado a las ${act.updatedAt}")
                Spacer(Modifier.weight(1f))
                OutlinedButton(onClick = { WatchManager.refreshAsync() }, enabled = conn == Conn.CONECTADO) {
                    Icon(Icons.Filled.Refresh, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Actualizar")
                }
            }
        }

        Section("Acciones rápidas") {
            Button(onClick = onExtras, modifier = Modifier.fillMaxWidth()) { Text("🖼 Poner mi foto en el reloj") }
            Button(onClick = onExtras, modifier = Modifier.fillMaxWidth()) { Text("🇨🇳 Estudiar chino") }
            Button(
                onClick = { WatchManager.findWatch() },
                enabled = conn == Conn.CONECTADO,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Filled.Vibration, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Hacer vibrar el reloj")
            }
            Hint("Desde el reloj también puedes usar \"Buscar teléfono\": el teléfono sonará aunque esté en silencio.")
        }

        Section("Estabilidad") {
            val since = Prefs.connectedSince
            if (conn == Conn.CONECTADO && since > 0) {
                val mins = (System.currentTimeMillis() - since) / 60_000
                Hint("Conectado sin cortes desde hace " + if (mins >= 60) "${mins / 60} h ${mins % 60} min" else "$mins min")
            }
            Hint("Desconexiones hoy: ${Prefs.disconnectsToday}")
            OutlinedButton(onClick = onSetup, modifier = Modifier.fillMaxWidth()) { Text("Revisar configuración") }
            if (!Prefs.companionAssociated) {
                Hint("Consejo: en Ajustes → \"Vincular como reloj del sistema\" para que Android no cierre la app.")
            }
        }
    }
}

internal const val HBAND = "com.veepoo.hband"

internal fun hbandInstalled(context: Context): Boolean = try {
    context.packageManager.getPackageInfo(HBAND, 0)
    true
} catch (_: PackageManager.NameNotFoundException) {
    false
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Hint(label)
    }
}
