package com.relojv45.app.ui.screens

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.relojv45.app.ui.Azul
import com.relojv45.app.ui.Hint
import com.relojv45.app.ui.Morado
import com.relojv45.app.ui.Rojo
import com.relojv45.app.ui.Section
import com.relojv45.app.watch.Conn
import com.relojv45.app.watch.LiveReading
import com.relojv45.app.watch.Measure
import com.relojv45.app.watch.WatchManager

@Composable
fun MeasureScreen() {
    val conn by WatchManager.conn.collectAsState()
    val live by WatchManager.live.collectAsState()
    val connected = conn == Conn.CONECTADO

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Medir ahora", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        if (!connected) Hint("Conecta el reloj para medir.")

        MeasureCard(Measure.PULSO, Icons.Filled.Favorite, Rojo, live, connected,
            "Unos 30 segundos. Mantén el brazo quieto.")
        MeasureCard(Measure.OXIGENO, Icons.Filled.Air, Azul, live, connected,
            "Oxígeno en sangre (SpO2). Si tu reloj no lo admite, no mostrará valor.")
        MeasureCard(Measure.PRESION, Icons.Filled.Speed, Morado, live, connected,
            "Presión arterial estimada. Si tu reloj no lo admite, no mostrará valor.")

        Hint(
            "Valores orientativos: el reloj no es un dispositivo médico. " +
                "Si un valor te preocupa, consulta con un profesional de la salud.",
        )
    }
}

@Composable
private fun MeasureCard(
    m: Measure,
    icon: ImageVector,
    color: Color,
    live: LiveReading,
    connected: Boolean,
    help: String,
) {
    val active = live.measure == m
    val lastOfThis = live.measure == null && live.status.contains(m.label.lowercase())
    Section(m.label) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = color)
            Spacer(Modifier.width(12.dp))
            Text(
                text = when {
                    active || lastOfThis -> live.value.ifEmpty { "—" }
                    else -> "—"
                },
                fontSize = 36.sp,
                fontWeight = FontWeight.Bold,
                color = if (active || lastOfThis) color else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (active) {
            Hint(live.status)
            if (live.progress in 1..99) {
                LinearProgressIndicator(progress = { live.progress / 100f }, modifier = Modifier.fillMaxWidth(), color = color)
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = color)
            }
        } else if (lastOfThis) {
            Hint(live.status)
        } else {
            Hint(help)
        }
        Button(
            onClick = { if (active) WatchManager.stopMeasure(keepValue = true) else WatchManager.startMeasure(m) },
            enabled = connected && (active || live.measure == null),
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = color),
        ) { Text(if (active) "Detener" else "Medir ${m.label.lowercase()}") }
    }
}
