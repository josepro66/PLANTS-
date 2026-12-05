package com.relojv45.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Watch
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.relojv45.app.ui.Hint
import com.relojv45.app.ui.Verde
import com.relojv45.app.watch.Conn
import com.relojv45.app.watch.FoundDevice
import com.relojv45.app.watch.WatchManager

/** Primera pantalla: buscar el reloj y vincularlo. */
@Composable
fun ConnectScreen(permissionsOk: Boolean, onRequestPermissions: () -> Unit, onPaired: () -> Unit) {
    val scanning by WatchManager.scanning.collectAsState()
    val found by WatchManager.found.collectAsState()
    val conn by WatchManager.conn.collectAsState()
    val log by WatchManager.logLines.collectAsState()

    LaunchedEffect(conn) {
        if (conn == Conn.CONECTADO) onPaired()
    }

    Column(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Reloj V45", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Hint(
            "Antes de buscar: cierra HBand (Ajustes > Aplicaciones > HBand > Forzar detención). " +
                "El reloj solo puede estar conectado a una app a la vez.",
        )

        if (!permissionsOk) {
            Text("La app necesita permiso de Bluetooth (\"Dispositivos cercanos\") para encontrar el reloj.")
            Button(onClick = onRequestPermissions, modifier = Modifier.fillMaxWidth()) { Text("Dar permisos") }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = { if (scanning) WatchManager.stopScan() else WatchManager.startScan() },
                    modifier = Modifier.weight(1f),
                ) { Text(if (scanning) "Detener búsqueda" else "Buscar reloj") }
                if (scanning) {
                    Spacer(Modifier.width(12.dp))
                    CircularProgressIndicator(Modifier.size(28.dp))
                }
            }

            if (conn != Conn.DESCONECTADO) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(conn.label)
                    Spacer(Modifier.weight(1f))
                    OutlinedButton(onClick = { WatchManager.forget() }) { Text("Cancelar") }
                }
            }

            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(found, key = { it.mac }) { d -> DeviceRow(d) { WatchManager.connectTo(d) } }
                if (found.isEmpty() && !scanning) {
                    item { Hint("Pulsa \"Buscar reloj\" con el reloj encendido y cerca del teléfono.") }
                }
            }
        }

        log.firstOrNull()?.let { Hint(it) }
    }
}

@Composable
private fun DeviceRow(d: FoundDevice, onClick: () -> Unit) {
    val likely = d.name.contains("V45", ignoreCase = true)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Watch, contentDescription = null, tint = if (likely) Verde else MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(d.name, fontWeight = FontWeight.SemiBold)
                Hint("${d.mac}  ·  señal ${d.rssi} dBm")
            }
            Text("Conectar", color = Verde)
        }
    }
    Spacer(Modifier.height(2.dp))
}
