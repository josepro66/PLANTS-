package com.relojv45.app.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import com.relojv45.app.BuildConfig
import com.relojv45.app.data.Prefs
import com.relojv45.app.service.CallControl
import com.relojv45.app.service.City
import com.relojv45.app.service.HealthSync
import com.relojv45.app.service.Weather
import com.relojv45.app.ui.Hint
import com.relojv45.app.ui.NumberField
import com.relojv45.app.ui.Section
import com.relojv45.app.ui.SwitchRow
import com.relojv45.app.ui.Verde
import com.relojv45.app.watch.Conn
import com.relojv45.app.watch.WatchAlarm
import com.relojv45.app.watch.WatchManager
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val DAYS = listOf("L", "M", "X", "J", "V", "S", "D")

private fun ago(t: Long): String =
    if (t <= 0L) "nunca" else SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date(t))

@Composable
fun ExtrasScreen() {
    val conn by WatchManager.conn.collectAsState()
    val connected = conn == Conn.CONECTADO

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Extras", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Hint("Versión ${BuildConfig.VERSION_CODE} de la app")
        ChineseSection(connected)
        ScreenSection(connected)
        PhotoFaceSection(connected)
        AlbumSection(connected)
        LabSection(connected)
        DialsSection(connected)
        WatchCapabilitiesSection()
        SwitchesSection(connected)
        RemindersSection(connected)
        TextAlarmsSection(connected)
        AlarmsSection(connected)
        ContactsCallsSection(connected)
        WatchLookSection(connected)
        WeatherSection(connected)
        MusicCallsSection()
        ClaudeSection(connected)
        HealthSection()
    }
}

// ---------------------------------------------------------------- funciones del reloj

@Composable
private fun WatchCapabilitiesSection() {
    val info by WatchManager.info.collectAsState()
    var open by remember { mutableStateOf(false) }
    Section("Qué puede hacer tu reloj") {
        if (info.features.isEmpty()) {
            Hint("Conecta el reloj: él mismo le dice a la app qué funciones tiene.")
        } else {
            Hint("Tu reloj tiene ${info.features.size} funciones. Firmware ${info.firmware}.")
            OutlinedButton(onClick = { open = !open }, modifier = Modifier.fillMaxWidth()) { Text(if (open) "Ocultar" else "Ver todas") }
            if (open) Text(info.features.joinToString(" · ") { com.relojv45.app.watch.WatchLabels.featureLabel(it) })
        }
    }
}

@Composable
private fun SwitchesSection(connected: Boolean) {
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<com.relojv45.app.watch.WatchSwitch>?>(null) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(connected) {
        if (connected && list == null) {
            busy = true
            list = WatchManager.readSwitches()
            busy = false
        }
    }
    Section("Funciones internas del reloj") {
        Hint("Interruptores del propio reloj. Recomendado: pulso automático, vibrar si se separa del teléfono y encender pantalla con avisos.")
        if (!connected) Hint("Conecta el reloj para verlas.")
        list?.forEach { sw ->
            SwitchRow(sw.label, sw.on, enabled = connected && !busy) { on ->
                busy = true
                scope.launch {
                    list = WatchManager.setSwitch(sw.key, on) ?: list
                    busy = false
                }
            }
        }
        if (connected && list == null && !busy) {
            OutlinedButton(onClick = {
                busy = true
                scope.launch { list = WatchManager.readSwitches(); busy = false }
            }, modifier = Modifier.fillMaxWidth()) { Text("Leer del reloj") }
        }
    }
}

@Composable
private fun ContactsCallsSection(connected: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val info by WatchManager.info.collectAsState()
    var contacts by remember { mutableStateOf<List<com.relojv45.app.watch.WatchContact>?>(null) }
    var msg by remember { mutableStateOf("") }
    var audio by remember { mutableStateOf("") }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val uri = r.data?.data ?: return@rememberLauncherForActivityResult
        val cursor = context.contentResolver.query(
            uri,
            arrayOf(android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER),
            null, null, null,
        )
        cursor?.use { c ->
            if (c.moveToFirst()) {
                val name = c.getString(0).orEmpty()
                val number = c.getString(1).orEmpty()
                msg = "Añadiendo $name…"
                scope.launch {
                    val r2 = WatchManager.addContact(name, number)
                    if (r2 != null) contacts = r2
                    msg = if (r2 != null) "$name añadido ✓" else "El reloj no aceptó el contacto"
                }
            }
        }
    }

    LaunchedEffect(connected, info.contacts) {
        if (connected && info.contacts && contacts == null) contacts = WatchManager.readContacts()
        if (connected) audio = WatchManager.readCallAudio() ?: ""
    }

    Section("Llamadas y contactos en el reloj") {
        Hint("Si tu V45 tiene micrófono y altavoz, puedes hablar por el reloj. Para eso usa un segundo Bluetooth (el del audio) que hay que emparejar una vez.")
        if (audio.isNotEmpty()) Text(audio, color = if (audio.contains("✓")) Verde else MaterialTheme.colorScheme.onSurface)
        Button(onClick = {
            audio = "Conectando…"
            WatchManager.connectCallAudio { audio = it }
        }, enabled = connected, modifier = Modifier.fillMaxWidth()) { Text("Activar llamadas por el reloj") }
        OutlinedButton(onClick = {
            context.startActivity(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS))
        }, modifier = Modifier.fillMaxWidth()) { Text("Abrir Bluetooth del teléfono") }
        Hint("Si no conecta: en Bluetooth del teléfono empareja el dispositivo \"${Prefs.deviceName}\" (a veces aparece con \"-call\" o \"Audio\") y activa \"Llamadas\".")

        if (info.contacts) {
            Text("Contactos en el reloj", fontWeight = FontWeight.SemiBold)
            contacts?.forEach { c ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(c.name)
                        Hint(c.number)
                    }
                    IconButton(onClick = {
                        scope.launch { WatchManager.deleteContact(c.id)?.let { contacts = it } }
                    }, enabled = connected) { Icon(Icons.Filled.Delete, contentDescription = "Borrar") }
                }
            }
            if (contacts?.isEmpty() == true) Hint("No hay contactos en el reloj.")
            Button(onClick = {
                picker.launch(Intent(Intent.ACTION_PICK, android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_URI))
            }, enabled = connected, modifier = Modifier.fillMaxWidth()) { Text("Añadir contacto al reloj") }
        }
        if (msg.isNotEmpty()) Hint(msg)
    }
}

// ---------------------------------------------------------------- recordatorios de salud

@Composable
private fun RemindersSection(connected: Boolean) {
    val scope = rememberCoroutineScope()
    val info by WatchManager.info.collectAsState()
    var list by remember { mutableStateOf<List<com.relojv45.app.watch.WatchReminder>?>(null) }
    var editing by remember { mutableStateOf<com.relojv45.app.watch.WatchReminder?>(null) }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }

    fun save(r: com.relojv45.app.watch.WatchReminder) {
        busy = true
        scope.launch {
            val ok = WatchManager.saveReminder(r)
            if (ok) list = list?.map { if (it.type == r.type) r else it }
            msg = if (ok) "${r.label}: guardado ✓" else "El reloj no aceptó el cambio"
            busy = false
        }
    }

    LaunchedEffect(connected, info.reminders) {
        if (connected && info.reminders && list == null) {
            busy = true
            list = WatchManager.readReminders()
            busy = false
        }
    }
    if (!info.reminders) return

    Section("⏰ Recordatorios en el reloj") {
        Hint("El reloj vibra cada cierto tiempo para recordarte cosas. Toca uno para cambiar el horario.")
        list?.forEach { r ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    TextButton(onClick = { editing = r }, enabled = connected && !busy) { Text(r.label) }
                    Hint(String.format(Locale.US, "Cada %d min · de %02d:%02d a %02d:%02d", r.interval, r.fromH, r.fromM, r.toH, r.toM))
                }
                Switch(checked = r.enabled, enabled = connected && !busy, onCheckedChange = { save(r.copy(enabled = it)) })
            }
        }
        if (list == null && connected && !busy) {
            OutlinedButton(onClick = {
                busy = true
                scope.launch { list = WatchManager.readReminders(); busy = false }
            }, modifier = Modifier.fillMaxWidth()) { Text("Leer del reloj") }
        }
        if (msg.isNotEmpty()) Hint(msg)
    }

    editing?.let { r ->
        var every by remember(r) { mutableIntStateOf(r.interval) }
        var from by remember(r) { mutableIntStateOf(r.fromH) }
        var to by remember(r) { mutableIntStateOf(r.toH) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(r.label) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    NumberField("Cada (minutos)", every, Modifier.fillMaxWidth()) { every = it }
                    Row {
                        NumberField("Desde (hora)", from, Modifier.weight(1f)) { from = it.coerceIn(0, 23) }
                        Spacer(Modifier.width(8.dp))
                        NumberField("Hasta (hora)", to, Modifier.weight(1f)) { to = it.coerceIn(0, 23) }
                    }
                    Hint("Entre 15 y 240 minutos.")
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    editing = null
                    save(r.copy(interval = every.coerceIn(15, 240), fromH = from, fromM = 0, toH = to, toM = 0, enabled = true))
                }) { Text("Guardar") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancelar") } },
        )
    }
}

// ---------------------------------------------------------------- alarmas con texto

@Composable
private fun TextAlarmsSection(connected: Boolean) {
    val scope = rememberCoroutineScope()
    val info by WatchManager.info.collectAsState()
    var list by remember { mutableStateOf<List<WatchAlarm>?>(null) }
    var editing by remember { mutableStateOf<WatchAlarm?>(null) }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }

    fun run(block: suspend () -> List<WatchAlarm>?) {
        busy = true
        scope.launch {
            val r = block()
            if (r != null) list = r
            msg = if (r != null) "" else "El reloj no contestó. Prueba otra vez."
            busy = false
        }
    }

    LaunchedEffect(connected, info.textAlarms) {
        if (connected && info.textAlarms && list == null) run { WatchManager.readTextAlarms() }
    }
    if (!info.textAlarms) return

    Section("📝 Alarmas con texto") {
        Hint("Como una alarma, pero el reloj muestra tu mensaje: \"Tomar pastilla\", \"Sacar al perro\", \"Llamar a mamá\"…")
        list?.forEach { a ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    TextButton(onClick = { editing = a }, enabled = connected && !busy) {
                        Text(String.format(Locale.US, "%02d:%02d  %s", a.hour, a.minute, a.label))
                    }
                    Hint(repeatLabel(a.repeat))
                }
                Switch(checked = a.enabled, enabled = connected && !busy, onCheckedChange = { on -> run { WatchManager.saveTextAlarm(a.copy(enabled = on)) } })
                IconButton(onClick = { run { WatchManager.deleteTextAlarm(a) } }, enabled = connected && !busy) {
                    Icon(Icons.Filled.Delete, contentDescription = "Borrar")
                }
            }
        }
        if (list?.isEmpty() == true) Hint("Aún no hay ninguna.")
        Button(
            onClick = { editing = WatchAlarm(-1, 9, 0, "1111111", true, "") },
            enabled = connected && !busy,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Nueva alarma con texto") }
        if (msg.isNotEmpty()) Hint(msg)
    }

    editing?.let { a ->
        var text by remember(a) { mutableStateOf(a.label) }
        AlarmDialog(
            initial = a,
            onDismiss = { editing = null },
            extra = {
                OutlinedTextField(text, { text = it.take(30) }, label = { Text("Texto que verás en el reloj") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            },
            onSave = { edited ->
                editing = null
                run { WatchManager.saveTextAlarm(edited.copy(label = text.ifBlank { "Recordatorio" })) }
            },
        )
    }
}

// ---------------------------------------------------------------- alarmas

@Composable
private fun AlarmsSection(connected: Boolean) {
    val scope = rememberCoroutineScope()
    var alarms by remember { mutableStateOf<List<WatchAlarm>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<WatchAlarm?>(null) }
    var error by remember { mutableStateOf("") }

    fun run(block: suspend () -> List<WatchAlarm>?) {
        busy = true
        scope.launch {
            val r = block()
            if (r != null) {
                alarms = r
                error = ""
            } else {
                error = "El reloj no contestó. Prueba otra vez."
            }
            busy = false
        }
    }

    LaunchedEffect(connected) {
        if (connected && alarms == null) run { WatchManager.readAlarms() }
    }

    Section("Alarmas del reloj") {
        if (!connected) Hint("Conecta el reloj para ver sus alarmas.")
        alarms?.let { list ->
            if (list.isEmpty()) Hint("No hay alarmas.")
            list.forEach { a ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        TextButton(onClick = { editing = a }, enabled = connected && !busy) {
                            Text(
                                String.format(Locale.US, "%02d:%02d", a.hour, a.minute),
                                style = MaterialTheme.typography.headlineSmall,
                            )
                        }
                        Hint(repeatLabel(a.repeat))
                    }
                    Switch(
                        checked = a.enabled,
                        enabled = connected && !busy,
                        onCheckedChange = { on -> run { WatchManager.saveAlarm(a.copy(enabled = on), list) } },
                    )
                    IconButton(onClick = { run { WatchManager.deleteAlarm(a, list) } }, enabled = connected && !busy) {
                        Icon(Icons.Filled.Delete, contentDescription = "Borrar")
                    }
                }
            }
        }
        if (error.isNotEmpty()) Hint(error)
        Row {
            Button(
                onClick = { editing = WatchAlarm(-1, 7, 0, "1111100") },
                enabled = connected && !busy,
                modifier = Modifier.weight(1f),
            ) { Text("Nueva alarma") }
            Spacer(Modifier.width(8.dp))
            OutlinedButton(
                onClick = { run { WatchManager.readAlarms() } },
                enabled = connected && !busy,
                modifier = Modifier.weight(1f),
            ) { Text(if (busy) "…" else "Leer del reloj") }
        }
    }

    editing?.let { a ->
        AlarmDialog(
            initial = a,
            onDismiss = { editing = null },
            onSave = { edited ->
                editing = null
                run { WatchManager.saveAlarm(edited, alarms.orEmpty()) }
            },
        )
    }
}

private fun repeatLabel(r: String): String = when {
    r == "1111111" -> "Todos los días"
    r == "1111100" -> "De lunes a viernes"
    r == "0000011" -> "Fines de semana"
    !r.contains('1') -> "Una vez"
    else -> r.mapIndexedNotNull { i, c -> if (c == '1') DAYS.getOrNull(i) else null }.joinToString(" ")
}

@Composable
private fun AlarmDialog(initial: WatchAlarm, onDismiss: () -> Unit, extra: @Composable () -> Unit = {}, onSave: (WatchAlarm) -> Unit) {
    var hour by remember { mutableIntStateOf(initial.hour) }
    var minute by remember { mutableIntStateOf(initial.minute) }
    var repeat by remember { mutableStateOf(initial.repeat.padEnd(7, '0').take(7)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.id < 0) "Nueva alarma" else "Editar alarma") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                extra()
                Row {
                    NumberField("Hora", hour, Modifier.weight(1f)) { hour = it.coerceIn(0, 23) }
                    Spacer(Modifier.width(8.dp))
                    NumberField("Minuto", minute, Modifier.weight(1f)) { minute = it.coerceIn(0, 59) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    DAYS.forEachIndexed { i, d ->
                        FilterChip(
                            selected = repeat[i] == '1',
                            onClick = {
                                val chars = repeat.toCharArray()
                                chars[i] = if (chars[i] == '1') '0' else '1'
                                repeat = String(chars)
                            },
                            label = { Text(d) },
                        )
                    }
                }
                Hint(repeatLabel(repeat))
                if (!WatchManager.info.value.alarm2) Hint("Tu reloj usa alarmas diarias simples (máximo 3).")
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(initial.copy(hour = hour, minute = minute, repeat = repeat, enabled = true)) }) {
                Text("Guardar")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

// ---------------------------------------------------------------- laboratorio

@Composable
private fun LabSection(connected: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val results = remember { androidx.compose.runtime.mutableStateMapOf<String, String>() }

    fun test(name: String, block: suspend () -> String) {
        busy = true
        results[name] = "Probando…"
        scope.launch {
            results[name] = block()
            busy = false
        }
    }

    Section("🧪 Laboratorio: funciones ocultas") {
        Hint("Tu reloj no anuncia estas funciones, pero puede que las tenga. Ahora se envían FORZADAS: la app se salta el bloqueo y le manda la orden directamente al reloj. Pulsa \"Probar\" con el reloj cerca y mira su pantalla.")
        listOf(
            "⏱ Temporizador (1 min)" to suspend { com.relojv45.app.watch.Lab.countdown(60) },
            "🌍 Reloj mundial (Madrid)" to suspend { com.relojv45.app.watch.Lab.worldClock("Madrid", 4) },
            "🖼 Imagen en el reloj" to suspend { com.relojv45.app.watch.Lab.imagePush(context) },
            "💬 Texto largo en el reloj" to suspend { com.relojv45.app.watch.Lab.textPush("Hola desde tu app 👋 Esto es una prueba del laboratorio.") },
            "📸 Cámara remota" to suspend { com.relojv45.app.watch.Lab.camera() },
        ).forEach { (name, block) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(name)
                    results[name]?.let { Hint(it) }
                }
                OutlinedButton(onClick = { test(name, block) }, enabled = connected && !busy) { Text("Probar") }
            }
        }
        Hint("🤖 Asistente de voz: solo existe si tu reloj trae un icono de IA o micrófono en su menú. Si lo ves, dímelo y lo conectamos.")
        Hint("Los resultados también quedan en Ajustes → Registro técnico.")
    }
}

// ---------------------------------------------------------------- esfera con foto

private val FACE_COLORS = listOf(
    "Blanco" to 0xFFFFFF, "Negro" to 0x000000, "Amarillo" to 0xFFD600,
    "Verde" to 0x3DDC84, "Azul" to 0x40C4FF, "Rosa" to 0xFF4FA3, "Rojo" to 0xFF5252,
)

@Composable
private fun PhotoFaceSection(connected: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var photo by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var pos by remember { mutableStateOf(runCatching { com.relojv45.app.watch.WatchFace.TimePos.valueOf(Prefs.faceTimePos) }.getOrDefault(com.relojv45.app.watch.WatchFace.TimePos.CENTRO)) }
    var color by remember { mutableIntStateOf(Prefs.faceTimeColor) }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    val crop = remember { CropState() }
    var size by remember { mutableStateOf(if (com.relojv45.app.watch.WatchFace.isRound()) 360 to 360 else 240 to 284) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            photo = com.relojv45.app.watch.WatchFace.load(context, uri)
            crop.reset()
            msg = if (photo == null) "No se pudo abrir la foto" else ""
        }
    }
    LaunchedEffect(connected, photo != null) {
        if (connected && photo != null) {
            size = WatchManager.exclusive { com.relojv45.app.watch.WatchFace.screenSize(context) }
        }
    }

    Section("🖼 Tu foto como esfera del reloj") {
        Hint("Elige una foto y recórtala: pellizca para acercar y arrastra para moverla. Lo que ves dentro del marco es justo lo que saldrá en el reloj. El envío tarda 1–2 minutos; deja el reloj cerca.")
        photo?.let { bmp ->
            PhotoCropper(bmp, crop, size.first.toFloat() / size.second, pos, color, round = com.relojv45.app.watch.WatchFace.isRound())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { photo = rotate90(bmp); crop.reset() }, enabled = !busy) { Text("↻ Girar") }
                OutlinedButton(onClick = { crop.reset() }, enabled = !busy) { Text("Reiniciar recorte") }
            }
        }
        OutlinedButton(
            onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(if (photo == null) "Elegir foto de la galería" else "Elegir otra foto") }

        if (photo != null) {
            Text("Posición de la hora", fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                com.relojv45.app.watch.WatchFace.TimePos.entries.forEach { p ->
                    FilterChip(selected = pos == p, onClick = { pos = p; Prefs.faceTimePos = p.name }, label = { Text(p.label) })
                }
            }
            Text("Color de la hora", fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                FACE_COLORS.forEach { (name, c) ->
                    FilterChip(selected = color == c, onClick = { color = c; Prefs.faceTimeColor = c }, label = { Text(name) })
                }
            }
            Hint("La posición y el color se aplican si tu reloj lo permite.")
            OutlinedButton(
                onClick = {
                    busy = true
                    msg = "Mandando solo el color…"
                    scope.launch {
                        msg = WatchManager.exclusive { com.relojv45.app.watch.WatchFace.restyle(context, pos, color) }
                        busy = false
                    }
                },
                enabled = connected && !busy,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Cambiar solo color y posición (rápido)") }
            Button(
                onClick = {
                    photo?.let { bmp ->
                        busy = true
                        msg = "Empezando…"
                        scope.launch {
                            msg = WatchManager.exclusive {
                                com.relojv45.app.watch.WatchFace.send(context, crop.crop(bmp), pos, color) { p -> msg = p }
                            }
                            busy = false
                        }
                    }
                },
                enabled = connected && !busy,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (busy) "Enviando…" else "Poner en el reloj") }
            OutlinedButton(
                onClick = {
                    photo?.let { bmp ->
                        scope.launch {
                            com.relojv45.app.watch.Album.add(context, crop.crop(bmp))
                            msg = "Guardada en el álbum ✓ (abajo, en \"Álbum de fotos\")"
                        }
                    }
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("➕ Guardar en el álbum") }
        }
        if (msg.isNotEmpty()) Hint(msg)
    }
}

private val ALBUM_EVERY = listOf("A mano" to 0, "30 min" to 30, "1 h" to 60, "3 h" to 180, "6 h" to 360, "1 día" to 1440)

@Composable
private fun AlbumSection(connected: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val photos by com.relojv45.app.watch.Album.photos.collectAsState()
    var every by remember { mutableIntStateOf(Prefs.albumEveryMin) }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { com.relojv45.app.watch.Album.refresh(context) }

    Section("🎞 Álbum de fotos del reloj") {
        Hint("Tu reloj guarda una sola foto a la vez, así que la app la va cambiando por ti. Recorta fotos arriba y pulsa \"Guardar en el álbum\". Luego elige cada cuánto cambian, o cámbialas a mano.")
        if (photos.isEmpty()) {
            Hint("Todavía no hay fotos en el álbum.")
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                photos.forEachIndexed { i, f ->
                    var thumb by remember(f) { mutableStateOf<android.graphics.Bitmap?>(null) }
                    LaunchedEffect(f) { thumb = com.relojv45.app.watch.Album.thumbnail(f) }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        thumb?.let {
                            androidx.compose.foundation.Image(
                                bitmap = it.asImageBitmap(),
                                contentDescription = "Foto ${i + 1}",
                                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                modifier = Modifier.width(72.dp).height(86.dp).clip(RoundedCornerShape(12.dp)),
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(if (i == Prefs.albumIndex) "▶ ${i + 1}" else "${i + 1}")
                            IconButton(onClick = { com.relojv45.app.watch.Album.remove(context, f) }, enabled = !busy) {
                                Icon(Icons.Filled.Delete, contentDescription = "Quitar")
                            }
                        }
                    }
                }
            }
            Text("Cambiar la foto sola", fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                ALBUM_EVERY.forEach { (label, min) ->
                    FilterChip(selected = every == min, onClick = { every = min; Prefs.albumEveryMin = min }, label = { Text(label) })
                }
            }
            if (every > 0) Hint("Cada cambio tarda 1–2 minutos y pone el reloj en la esfera de foto. Necesita el reloj conectado.")
            Button(
                onClick = {
                    busy = true
                    msg = "Empezando…"
                    scope.launch {
                        msg = com.relojv45.app.watch.Album.next(context) { p -> msg = p }
                        busy = false
                    }
                },
                enabled = connected && !busy,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (busy) "Enviando…" else "⏭ Poner la siguiente foto ahora") }
        }
        if (msg.isNotEmpty()) Hint(msg)
    }
}

// ---------------------------------------------------------------- vibracion y esfera

@Composable
private fun WatchLookSection(connected: Boolean) {
    val scope = rememberCoroutineScope()
    val info by WatchManager.info.collectAsState()
    var level by remember { mutableIntStateOf(Prefs.motorLevel) }
    var msg by remember { mutableStateOf("") }

    LaunchedEffect(connected) { if (connected) WatchManager.readWatchFace() }

    Section("Vibración y esfera del reloj") {
        Text("Fuerza de la vibración", fontWeight = FontWeight.SemiBold)
        Hint("El V45 no tiene altavoz: avisa vibrando. Elige lo fuerte que vibra.")
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Suave", "Media", "Fuerte").forEachIndexed { i, label ->
                FilterChip(
                    selected = level == i,
                    enabled = connected,
                    onClick = {
                        msg = "Cambiando…"
                        scope.launch {
                            val ok = WatchManager.setVibration(i)
                            if (ok) level = i
                            msg = if (ok) "Listo ✓ (prueba con \"Hacer vibrar el reloj\" en Inicio)" else "Tu reloj no permite cambiar la vibración"
                        }
                    },
                    label = { Text(label) },
                )
            }
        }
        Text("Esfera (pantalla principal)", fontWeight = FontWeight.SemiBold)
        val count = if (info.faces > 0) info.faces else 5
        if (info.faces == 0) Hint("Tu reloj no dice cuántas esferas tiene; prueba con estas.")
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            (0 until count).forEach { i ->
                FilterChip(
                    selected = info.currentFace == i,
                    enabled = connected,
                    onClick = {
                        msg = "Cambiando esfera…"
                        scope.launch { msg = if (WatchManager.setWatchFace(i)) "Esfera ${i + 1} puesta ✓" else "No se pudo cambiar la esfera" }
                    },
                    label = { Text("${i + 1}") },
                )
            }
        }
        if (msg.isNotEmpty()) Hint(msg)
    }
}

// ---------------------------------------------------------------- avisos de Claude y resumen

@Composable
private fun ClaudeSection(connected: Boolean) {
    var summary by remember { mutableStateOf(Prefs.morningSummary) }
    var claudeOn by remember { mutableStateOf(Prefs.isAppForwarded("com.anthropic.claude")) }
    Section("Avisos de Claude y resumen diario") {
        if (BuildConfig.REENVIO_AVISOS) {
            SwitchRow("Reenviar al reloj las notificaciones de Claude", claudeOn) {
                claudeOn = it
                Prefs.setAppForward("com.anthropic.claude", it)
            }
            Hint("Cuando Claude termine una tarea o te responda, el reloj vibrará con el mensaje.")
        }
        SwitchRow("Resumen de buenos días en el reloj", summary) { summary = it; Prefs.morningSummary = it }
        Hint("Cada mañana (7 a 11 h): horas de sueño, pasos de ayer y el clima.")
        OutlinedButton(
            onClick = { WatchManager.sendTextAsync("Claude", "¡Hola! Tu reloj y la app están funcionando ✓") },
            enabled = connected,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Enviar mensaje de prueba al reloj") }
    }
}

// ---------------------------------------------------------------- clima

@Composable
private fun WeatherSection(connected: Boolean) {
    val scope = rememberCoroutineScope()
    val info by WatchManager.info.collectAsState()
    var enabled by remember { mutableStateOf(Prefs.weatherEnabled) }
    var query by remember { mutableStateOf(Prefs.weatherCity) }
    var results by remember { mutableStateOf<List<City>>(emptyList()) }
    var status by remember { mutableStateOf("") }
    var city by remember { mutableStateOf(Prefs.weatherCity) }

    Section("Clima en el reloj") {
        if (connected && !info.weather) Hint("Tu reloj no anuncia la función de clima; puedes probar igualmente.")
        SwitchRow("Enviar el pronóstico cada 2 horas", enabled) {
            enabled = it
            Prefs.weatherEnabled = it
        }
        if (city.isNotBlank()) Hint("Ciudad: $city · último envío: ${ago(Prefs.weatherLastSent)}")
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(query, { query = it.take(40) }, label = { Text("Ciudad") }, singleLine = true, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = {
                    status = "Buscando…"
                    scope.launch {
                        results = runCatching { Weather.searchCity(query) }.getOrElse {
                            status = "Sin internet o sin respuesta"
                            emptyList()
                        }
                        if (results.isEmpty() && status == "Buscando…") status = "No se encontró"
                        if (results.isNotEmpty()) status = ""
                    }
                },
                enabled = query.isNotBlank(),
            ) { Text("Buscar") }
        }
        results.forEach { c ->
            TextButton(onClick = {
                Prefs.weatherCity = c.name
                Prefs.weatherLat = c.lat
                Prefs.weatherLon = c.lon
                Prefs.weatherEnabled = true
                Prefs.weatherLastSent = 0L
                enabled = true
                city = c.name
                query = c.name
                results = emptyList()
                status = "Enviando…"
                scope.launch { status = if (Weather.update(force = true)) "Enviado ✓" else "No se pudo enviar (¿reloj conectado?)" }
            }, modifier = Modifier.fillMaxWidth()) {
                Text("${c.name} — ${c.detail}")
            }
        }
        OutlinedButton(
            onClick = {
                status = "Enviando…"
                scope.launch { status = if (Weather.update(force = true)) "Enviado ✓" else "No se pudo enviar" }
            },
            enabled = connected && city.isNotBlank() && enabled,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Enviar ahora") }
        if (status.isNotEmpty()) Hint(status)
        Hint("Datos de Open-Meteo (gratis, sin cuenta).")
    }
}

// ---------------------------------------------------------------- musica y llamadas

@Composable
private fun MusicCallsSection() {
    val context = LocalContext.current
    var calls by remember { mutableStateOf(Prefs.callControlEnabled && CallControl.hasPermission(context)) }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        calls = ok
        Prefs.callControlEnabled = ok
    }
    Section("Música y llamadas") {
        Hint(
            "Los botones de música del reloj controlan lo que suene en el teléfono (Spotify, YouTube Music…): " +
                "pausa, siguiente, anterior y volumen. " +
                if (BuildConfig.REENVIO_AVISOS) "El título de la canción se muestra en el reloj." else
                    "Para ver el título de la canción en el reloj hace falta la versión completa.",
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = { com.relojv45.app.service.MediaBridge.playPause(context) }, modifier = Modifier.weight(1f)) { Text("⏯ Probar") }
            OutlinedButton(onClick = {
                val i = context.packageManager.getLaunchIntentForPackage("com.spotify.music")
                    ?: Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=com.spotify.music"))
                context.startActivity(i)
            }, modifier = Modifier.weight(1f)) { Text("Abrir Spotify") }
        }
        Hint("En el reloj, entra en la pantalla de Música. Si Spotify no responde, dale play una vez en el teléfono y después ya lo controlas desde el reloj.")
        SwitchRow("Colgar y contestar llamadas desde el reloj", calls) { on ->
            if (on && !CallControl.hasPermission(context)) {
                permLauncher.launch(Manifest.permission.ANSWER_PHONE_CALLS)
            } else {
                calls = on
                Prefs.callControlEnabled = on
            }
        }
        Hint("Silenciar el timbre funciona siempre.")
    }
}

// ---------------------------------------------------------------- health connect

@Composable
private fun HealthSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val available = remember { HealthSync.available(context) }
    var granted by remember { mutableStateOf(false) }
    var enabled by remember { mutableStateOf(Prefs.healthConnectEnabled) }
    var autoSync by remember { mutableStateOf(Prefs.autoSyncEnabled) }
    var status by remember { mutableStateOf("") }

    LaunchedEffect(Unit) { if (available) granted = HealthSync.hasPermissions(context) }

    val launcher = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { set ->
        granted = set.containsAll(HealthSync.PERMISSIONS)
        enabled = granted
        Prefs.healthConnectEnabled = granted
        status = if (granted) "Permiso concedido ✓" else "Sin permiso"
    }

    Section("Sincronización automática") {
        SwitchRow("Leer el historial del reloj cada 3 horas", autoSync) { autoSync = it; Prefs.autoSyncEnabled = it }
        Hint("Última: ${ago(Prefs.lastAutoSync)}. Así no pierdes datos aunque el reloj solo guarde unos días.")
        if (!available) {
            Hint("Health Connect no está disponible en este teléfono.")
            OutlinedButton(onClick = {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=com.google.android.apps.healthdata")))
            }, modifier = Modifier.fillMaxWidth()) { Text("Instalar Health Connect") }
        } else {
            SwitchRow("Copiar a Health Connect (Google Fit, etc.)", enabled && granted) { on ->
                if (on && !granted) {
                    launcher.launch(HealthSync.PERMISSIONS)
                } else {
                    enabled = on
                    Prefs.healthConnectEnabled = on
                }
            }
            if (granted) Text("Permiso concedido ✓", color = Verde)
            Hint("Pasos, pulso y sueño. Última exportación: ${ago(Prefs.lastHealthExport)}")
            OutlinedButton(
                onClick = {
                    status = "Exportando…"
                    scope.launch {
                        val n = HealthSync.export(context)
                        status = if (n >= 0) "$n registros exportados" else "Falló (mira el registro técnico)"
                    }
                },
                enabled = granted,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Exportar ahora") }
        }
        if (status.isNotEmpty()) Hint(status)
    }
}

// ---------------------------------------------------------------- pantalla

@Composable
private fun ScreenSection(connected: Boolean) {
    val scope = rememberCoroutineScope()
    var b by remember { mutableStateOf(WatchManager.brightness) }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    var tried by remember { mutableStateOf(false) }
    LaunchedEffect(connected) {
        if (connected && b == null && !tried) {
            busy = true; tried = true
            b = WatchManager.readBrightness()
            if (b == null) msg = "El reloj no respondió al leer el brillo."
            busy = false
        }
    }
    fun send(nb: com.relojv45.app.watch.WatchBrightness) {
        busy = true
        scope.launch {
            val ok = WatchManager.setBrightness(nb)
            if (ok) b = nb
            msg = if (ok) "Brillo cambiado ✓" else "El reloj no aceptó el cambio"
            busy = false
        }
    }
    Section("☀ Brillo del reloj") {
        val cur = b
        if (!connected) Hint("Conecta el reloj para cambiar el brillo.")
        if (cur != null) {
            Hint("Nivel 1 = más oscuro, ${cur.max} = máximo.")
            Text("De día: ${cur.day} de ${cur.max}", fontWeight = FontWeight.Bold)
            Slider(
                value = cur.day.toFloat(),
                onValueChange = { b = cur.copy(day = it.toInt()) },
                onValueChangeFinished = { b?.let { send(it) } },
                valueRange = 1f..cur.max.toFloat(),
                steps = (cur.max - 2).coerceAtLeast(0),
                enabled = connected && !busy,
            )
            Text(
                "De noche (%02d:%02d–%02d:%02d): ${cur.night} de ${cur.max}".format(cur.nightFromH, cur.nightFromM, cur.nightToH, cur.nightToM),
                fontWeight = FontWeight.Bold,
            )
            Slider(
                value = cur.night.toFloat(),
                onValueChange = { b = cur.copy(night = it.toInt()) },
                onValueChangeFinished = { b?.let { send(it) } },
                valueRange = 1f..cur.max.toFloat(),
                steps = (cur.max - 2).coerceAtLeast(0),
                enabled = connected && !busy,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { send(cur.copy(day = cur.max, night = cur.max)) }, enabled = connected && !busy) { Text("Todo al máximo") }
                OutlinedButton(onClick = { send(cur.copy(day = cur.max, night = (cur.max / 2).coerceAtLeast(1))) }, enabled = connected && !busy) { Text("Máx. de día") }
            }
            if (cur.auto != 0) {
                SwitchRow("Brillo automático", cur.autoOn, enabled = connected && !busy) { on ->
                    send(cur.copy(auto = if (on) 1 else 2))
                }
            }
        }
        if (connected && cur == null && !busy) {
            OutlinedButton(onClick = {
                busy = true
                scope.launch {
                    b = WatchManager.readBrightness()
                    msg = if (b == null) "El reloj no respondió al leer el brillo." else ""
                    busy = false
                }
            }, modifier = Modifier.fillMaxWidth()) { Text("Leer del reloj") }
            Hint("Prueba a mandar un nivel directamente (1 = oscuro, 5 = máximo):")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (1..5).forEach { n ->
                    FilterChip(selected = false, onClick = {
                        send(com.relojv45.app.watch.WatchBrightness(day = n, night = n, max = 5))
                    }, enabled = !busy, label = { Text("$n") })
                }
            }
            Hint("Si ninguno funciona, el reloj solo deja cambiar el brillo desde su propio menú: desliza en el reloj y busca Ajustes → Brillo (icono ☀).")
        }
        if (msg.isNotEmpty()) Text(msg)
    }
    Section("Pantalla del reloj") {
        Hint("Cuánto tiempo se queda encendida la pantalla (si tu reloj lo permite).")
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(5, 8, 10, 15, 20).forEach { s ->
                FilterChip(selected = false, onClick = { WatchManager.setScreenOnTime(s) }, enabled = connected, label = { Text("$s s") })
            }
        }
    }
}

// ---------------------------------------------------------------- esferas propias (paso 1)

@Composable
private fun DialsSection(connected: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var dials by remember { mutableStateOf<List<com.relojv45.app.watch.JLDials.Dial>?>(null) }
    var free by remember { mutableStateOf<Long?>(null) }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    val analysis = remember { androidx.compose.runtime.mutableStateMapOf<String, String>() }

    Section("🛠 Esferas propias · paso 1: copia de seguridad") {
        Hint("Antes de crear esferas nuestras, la app guarda una copia de las esferas que trae tu reloj (solo LEE, no cambia nada). Las copias quedan en el teléfono y en Descargas/RelojV45. Así, si algo sale mal, se pueden volver a poner.")
        OutlinedButton(
            onClick = {
                busy = true
                msg = "Leyendo las esferas del reloj…"
                scope.launch {
                    val r = WatchManager.exclusive { com.relojv45.app.watch.JLDials.list() }
                    if (r == null) {
                        msg = if (!com.relojv45.app.watch.JLDials.isJL()) "Tu reloj no usa el chip JieLi: este método no aplica." else "El reloj no respondió."
                    } else {
                        dials = r.first; free = r.second
                        msg = "${r.first.size} esferas en el reloj" + (r.second?.let { " · espacio libre ${it / 1024} KB" } ?: "")
                    }
                    busy = false
                }
            },
            enabled = connected && !busy,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Leer esferas del reloj") }

        dials?.forEach { d ->
            Text("${if (d.inUse) "▶ " else ""}${d.name} · ${d.size / 1024} KB", fontWeight = if (d.inUse) FontWeight.Bold else FontWeight.Normal)
            analysis[d.name]?.let { Hint(it) }
        }

        if (!dials.isNullOrEmpty()) {
            Button(
                onClick = {
                    busy = true
                    scope.launch {
                        var ok = 0
                        val list = dials.orEmpty()
                        list.forEachIndexed { i, d ->
                            msg = "Copiando ${d.name} (${i + 1}/${list.size})…"
                            val (file, text) = WatchManager.exclusive {
                                com.relojv45.app.watch.JLDials.backup(context, d) { p -> msg = "Copiando ${d.name} (${i + 1}/${list.size})… $p%" }
                            }
                            analysis[d.name] = if (file != null) { ok++; "$text · " + com.relojv45.app.watch.JLDials.analyze(file) } else text
                            file?.let { WatchManager.log("Análisis ${d.name}: " + com.relojv45.app.watch.JLDials.analyze(it)) }
                        }
                        msg = "Copia terminada: $ok de ${list.size} esferas guardadas. Mándame una captura de esta lista."
                        busy = false
                    }
                },
                enabled = connected && !busy,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (busy) "Trabajando…" else "💾 Hacer copia de seguridad de todas") }
        }
        if (msg.isNotEmpty()) Hint(msg)
    }
}

// ---------------------------------------------------------------- estudiar chino

@Composable
private fun ChineseSection(connected: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val words = com.relojv45.app.service.Chinese.words
    var on by remember { mutableStateOf(Prefs.chinoOn) }
    var every by remember { mutableIntStateOf(Prefs.chinoEveryMin) }
    var from by remember { mutableIntStateOf(Prefs.chinoFrom) }
    var to by remember { mutableIntStateOf(Prefs.chinoTo) }
    var quiz by remember { mutableStateOf(Prefs.chinoQuiz) }
    var nums by remember { mutableStateOf(Prefs.chinoToneNumbers) }
    var faceEvery by remember { mutableIntStateOf(Prefs.chinoFaceEveryMin) }
    var current by remember { mutableIntStateOf(Prefs.chinoLastWord.takeIf { it in words.indices } ?: com.relojv45.app.service.Chinese.pick()) }
    var learned by remember { mutableIntStateOf(com.relojv45.app.service.Chinese.learnedCount()) }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }

    Section("🇨🇳 Estudiar chino") {
        Hint("Palabras del nivel HSK 1 (${words.size} palabras). Te llegan al reloj como aviso y las que fallas se repiten más.")
        Text("Aprendidas: $learned de ${words.size}", fontWeight = FontWeight.Bold)

        val w = words[current]
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(w.hanzi, style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Bold)
            Text(com.relojv45.app.service.Chinese.pinyin(w), style = MaterialTheme.typography.titleLarge)
            Text(w.es)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                com.relojv45.app.service.Chinese.answer(current, true)
                learned = com.relojv45.app.service.Chinese.learnedCount()
                current = com.relojv45.app.service.Chinese.pick()
            }) { Text("✓ La sabía") }
            OutlinedButton(onClick = {
                com.relojv45.app.service.Chinese.answer(current, false)
                current = com.relojv45.app.service.Chinese.pick()
            }) { Text("✗ No la sabía") }
        }
        var speaking by remember { mutableStateOf(false) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                speaking = true
                scope.launch {
                    msg = com.relojv45.app.service.ChineseVoice.speak(context, w.hanzi, onWatch = false)
                    speaking = false
                }
            }, enabled = !speaking) { Text("🔊 Escuchar") }
            Button(onClick = {
                speaking = true
                msg = "Abriendo el audio del reloj…"
                scope.launch {
                    msg = com.relojv45.app.service.ChineseVoice.speak(context, w.hanzi, onWatch = true)
                    speaking = false
                }
            }, enabled = !speaking) { Text("⌚🔊 Escuchar en el reloj") }
        }
        OutlinedButton(onClick = {
            msg = "Conectando el audio del reloj…"
            WatchManager.connectCallAudio { msg = it }
        }, enabled = connected, modifier = Modifier.fillMaxWidth()) { Text("Conectar audio del reloj (una vez)") }
        OutlinedButton(
            onClick = {
                com.relojv45.app.service.Chinese.sendCard(current)
                msg = if (Prefs.chinoQuiz) "Enviada. El significado llega en 1 minuto." else "Enviada al reloj."
            },
            enabled = connected,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("⌚ Mandar esta palabra al reloj") }

        SwitchRow("Mandarme palabras al reloj solas", on) { on = it; Prefs.chinoOn = it }
        if (on) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                listOf("5 min" to 5, "15 min" to 15, "30 min" to 30, "1 h" to 60, "2 h" to 120).forEach { (l, m) ->
                    FilterChip(selected = every == m, onClick = { every = m; Prefs.chinoEveryMin = m }, label = { Text("Cada $l") })
                }
            }
            Text("Desde las", fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(7, 8, 9, 10).forEach { h -> FilterChip(selected = from == h, onClick = { from = h; Prefs.chinoFrom = h }, label = { Text("$h:00") }) }
            }
            Text("Hasta las", fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(20, 21, 22, 23).forEach { h -> FilterChip(selected = to == h, onClick = { to = h; Prefs.chinoTo = h }, label = { Text("$h:00") }) }
            }
        }
        SwitchRow("Modo pregunta (el significado llega 1 min después)", quiz) { quiz = it; Prefs.chinoQuiz = it }
        SwitchRow("Pinyin con números (ni3 hao3)", nums) { nums = it; Prefs.chinoToneNumbers = it }
        var hanzi by remember { mutableStateOf(Prefs.chinoHanziAvisos) }
        SwitchRow("Caracteres chinos en los avisos", hanzi) { hanzi = it; Prefs.chinoHanziAvisos = it }
        OutlinedButton(
            onClick = { com.relojv45.app.service.Chinese.fontTest(); msg = "Mandé 3 avisos de prueba (Prueba 1, 2 y 3). Mira cuáles llegan y cómo se ven." },
            enabled = connected,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("🔤 Probar qué letras muestra el reloj") }
        Hint("El número indica el tono (1 = ā, 2 = á, 3 = ǎ, 4 = à). Solo afecta a los avisos: en la esfera siempre salen los acentos. Si en el reloj ves cuadritos en vez de los acentos del pinyin, activa los números. Si los caracteres chinos salen como cuadritos, usa la esfera de abajo: ahí siempre se ven bien.")

        Text("Palabra del día en la esfera", fontWeight = FontWeight.SemiBold)
        val preview = remember(current) {
            com.relojv45.app.service.Chinese.faceBitmap(w, 360, 360, w.pinyin).asImageBitmap()
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
                androidx.compose.foundation.Image(
                    bitmap = preview,
                    contentDescription = "Vista previa",
                    modifier = Modifier.width(180.dp).height(180.dp).clip(androidx.compose.foundation.shape.CircleShape),
                )
                Column(Modifier.padding(top = 92.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("👣 1234", color = androidx.compose.ui.graphics.Color.White, style = MaterialTheme.typography.labelSmall)
                    Text("12:05", color = androidx.compose.ui.graphics.Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("Sat 05", color = androidx.compose.ui.graphics.Color.White, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        Hint("Así quedará: la hora, los pasos y la fecha los pone el reloj en la parte de abajo.")
        Button(
            onClick = {
                busy = true
                msg = "Empezando…"
                scope.launch {
                    msg = com.relojv45.app.service.Chinese.sendFace(context, current) { p -> msg = p }
                    busy = false
                }
            },
            enabled = connected && !busy,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(if (busy) "Enviando…" else "Poner esta palabra como esfera") }
        Text("Cambiar la palabra de la esfera sola", fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            listOf("No" to 0, "30 min" to 30, "1 h" to 60, "3 h" to 180, "Cada mañana" to 1440).forEach { (l, m) ->
                FilterChip(selected = faceEvery == m, onClick = { faceEvery = m; Prefs.chinoFaceEveryMin = m; Prefs.chinoFaceLast = 0L }, label = { Text(l) })
            }
        }
        if (faceEvery in 1..59) Hint("⚠ Cada cambio de esfera tarda 1–2 min por Bluetooth y escribe en la memoria del reloj: cada 30 min gasta bastante batería. Recomendado: cada 1 h o más.")
        if (faceEvery > 0) Hint("Solo cambia en tu horario de estudio (o cada mañana desde las 7:00). Mientras esté activo, el álbum de fotos no rota.")
        if (msg.isNotEmpty()) Hint(msg)
    }
}
