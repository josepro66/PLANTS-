package com.relojv45.app.ui.screens

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.relojv45.app.data.DayRecord
import com.relojv45.app.data.HalfHour
import com.relojv45.app.data.HistoryStore
import com.relojv45.app.ui.Hint
import com.relojv45.app.ui.Morado
import com.relojv45.app.ui.Rojo
import com.relojv45.app.ui.Section
import com.relojv45.app.ui.Verde
import com.relojv45.app.watch.Conn
import com.relojv45.app.watch.WatchManager
import java.util.Locale

@Composable
fun HistoryScreen() {
    val conn by WatchManager.conn.collectAsState()
    val progress by WatchManager.syncProgress.collectAsState()
    val version by WatchManager.historyVersion.collectAsState()
    val days = remember(version) { HistoryStore.loadAll() }
    val context = LocalContext.current

    LazyColumn(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Spacer(Modifier.height(16.dp))
            Text("Historial", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Hint("El reloj guarda pocos días. Sincroniza a menudo: aquí se conserva todo.")
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = { WatchManager.syncHistory() },
                    enabled = conn == Conn.CONECTADO && progress == null,
                    modifier = Modifier.weight(1f),
                ) { Text("Sincronizar con el reloj") }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(
                    onClick = {
                        val file = HistoryStore.exportCsv(context)
                        val uri = FileProvider.getUriForFile(context, context.packageName + ".archivos", file)
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/csv"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(send, "Exportar historial"))
                    },
                    enabled = days.isNotEmpty(),
                ) { Text("Exportar CSV") }
            }
            progress?.let {
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Hint(it)
                }
            }
        }
        if (days.isEmpty()) {
            item { Hint("Todavía no hay datos. Pulsa \"Sincronizar con el reloj\".") }
        }
        items(days, key = { it.date }) { DayCard(it) }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun DayCard(day: DayRecord) {
    var expanded by remember { mutableStateOf(false) }
    Section(day.date, Modifier.clickable { expanded = !expanded }) {
        Row(Modifier.fillMaxWidth()) {
            Mini("Pasos", String.format(Locale.getDefault(), "%,d", day.totalSteps), Modifier.weight(1f))
            Mini("Pulso medio", if (day.avgBpm > 0) "${day.avgBpm}" else "—", Modifier.weight(1f))
            Mini("Mín / máx", if (day.maxBpm > 0) "${day.minBpm} / ${day.maxBpm}" else "—", Modifier.weight(1f))
        }
        day.sleep?.let { s ->
            val h = s.totalMin / 60
            val m = s.totalMin % 60
            Text("Sueño: ${h} h ${m} min  (${s.sleepDown} → ${s.sleepUp})", color = Morado)
            Hint("Profundo ${s.deepMin} min · ligero ${s.lightMin} min · despertares ${s.wakeCount}")
        }
        if (expanded && day.halfHours.isNotEmpty()) {
            Hint("Pulso a lo largo del día")
            HeartChart(day.halfHours)
            Hint("Pasos cada media hora")
            StepsChart(day.halfHours)
        } else if (day.halfHours.isNotEmpty()) {
            Hint("Toca para ver las gráficas")
        }
    }
}

@Composable
private fun Mini(label: String, value: String, modifier: Modifier) {
    Column(modifier) {
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Hint(label)
    }
}

/** Minutos desde medianoche, para colocar cada punto en el eje X (0-24 h). */
private fun minutesOf(time: String): Int {
    val p = time.split(":")
    return (p.getOrNull(0)?.toIntOrNull() ?: 0) * 60 + (p.getOrNull(1)?.toIntOrNull() ?: 0)
}

@Composable
private fun HeartChart(items: List<HalfHour>) {
    val points = items.filter { it.bpm > 0 }
    if (points.isEmpty()) {
        Hint("Sin datos de pulso")
        return
    }
    val min = (points.minOf { it.bpm } - 10).coerceAtLeast(30)
    val max = points.maxOf { it.bpm } + 10
    val grid = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.2f)
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(140.dp),
    ) {
        for (i in 0..4) {
            val y = size.height * i / 4f
            drawLine(grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
        }
        val path = Path()
        points.forEachIndexed { i, p ->
            val x = size.width * minutesOf(p.time) / 1440f
            val y = size.height * (1f - (p.bpm - min).toFloat() / (max - min))
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            drawCircle(Rojo, radius = 3.dp.toPx(), center = Offset(x, y))
        }
        drawPath(path, Rojo, style = Stroke(width = 2.dp.toPx()))
    }
    Row(Modifier.fillMaxWidth()) {
        Hint("0 h")
        Spacer(Modifier.weight(1f))
        Hint("12 h")
        Spacer(Modifier.weight(1f))
        Hint("24 h")
    }
    Hint("Escala: $min – $max lpm")
}

@Composable
private fun StepsChart(items: List<HalfHour>) {
    val max = items.maxOfOrNull { it.steps }?.coerceAtLeast(1) ?: 1
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(90.dp),
    ) {
        val slot = size.width / 48f
        items.forEach { h ->
            if (h.steps <= 0) return@forEach
            val x = slot * (minutesOf(h.time) / 30)
            val barH = size.height * h.steps / max
            drawRect(Verde, topLeft = Offset(x + 1f, size.height - barH), size = Size(slot - 2f, barH))
        }
        drawLine(Color.Gray, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1f)
    }
    Hint("Máximo: $max pasos en media hora")
}
