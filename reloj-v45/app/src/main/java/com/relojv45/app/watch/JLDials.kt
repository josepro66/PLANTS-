package com.relojv45.app.watch

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import com.inuker.bluetooth.library.jieli.dial.JLWatchFaceManager
import com.inuker.bluetooth.library.jieli.dial.WatchInfo
import com.inuker.bluetooth.library.jieli.response.RcspAuthResponse
import com.jieli.jl_fatfs.model.FatFile
import com.jieli.jl_filebrowse.util.DeviceChoseUtil
import com.jieli.jl_rcsp.interfaces.watch.OnWatchOpCallback
import com.jieli.jl_rcsp.model.base.BaseError
import com.jieli.jl_rcsp.task.GetFileByNameTask
import com.jieli.jl_rcsp.task.TaskListener
import com.veepoo.protocol.VPOperateManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Esferas del chip JieLi: listar, hacer copia de seguridad (descargarlas del reloj al
 * telefono) y analizar su formato. Solo LEE del reloj: no cambia nada.
 */
object JLDials {
    private val vp get() = VPOperateManager.getInstance()
    private val jl get() = com.inuker.bluetooth.library.jieli.dial.WatchManager.getInstance()

    data class Dial(val name: String, val path: String, val size: Long, val inUse: Boolean, val customBg: String?)

    fun isJL(): Boolean = runCatching { vp.isJLDevice }.getOrDefault(false)

    private suspend fun prepare(): Boolean {
        WatchFace.await<Boolean>(15_000) { done ->
            vp.startJLDeviceAuth(object : RcspAuthResponse {
                override fun onRcspAuthStart() {}
                override fun onRcspAuthSuccess() = done(true)
                override fun onRcspAuthFailed() = done(false)
            })
        }
        if (!runCatching { vp.isJLSDKFileSystemInit }.getOrDefault(true)) {
            WatchFace.await<Boolean>(30_000) { done ->
                vp.listJLWatchList(object : JLWatchFaceManager.OnWatchDialInfoGetListener {
                    override fun onGettingWatchDialInfo() {}
                    override fun onWatchDialInfoGetStart() {}
                    override fun onWatchDialInfoGetComplete() = done(true)
                    override fun onWatchDialInfoGetSuccess(system: MutableList<FatFile>?, server: MutableList<FatFile>?, pic: FatFile?) = done(true)
                    override fun onWatchDialInfoGetFailed(error: BaseError?) = done(false)
                })
            }
        }
        return true
    }

    /** Lista las esferas guardadas en el reloj y el espacio libre. */
    suspend fun list(): Pair<List<Dial>, Long?>? {
        if (!isJL()) return null
        prepare()
        val infos = WatchFace.await<List<WatchInfo>?>(30_000) { done ->
            jl.listWatchFileList(object : OnWatchOpCallback<ArrayList<WatchInfo>> {
                override fun onSuccess(result: ArrayList<WatchInfo>?) = done(result ?: emptyList())
                override fun onFailed(error: BaseError?) = done(null)
            })
        }
        val dials = infos.orEmpty().map { w ->
            Dial(
                name = w.name ?: w.fatFile?.name ?: "?",
                path = w.fatFile?.path ?: "",
                size = w.fatFile?.size ?: w.size,
                inUse = w.status == WatchInfo.WATCH_STATUS_USING,
                customBg = w.customBgFatPath,
            )
        }
        // Algunos relojes no rellenan WatchInfo: usamos la lista de archivos FAT directamente.
        val all = if (dials.isNotEmpty()) dials else runCatching { jl.devFatFileList }.getOrNull().orEmpty().map { f ->
            Dial(f.name ?: "?", f.path ?: "", f.size, false, null)
        }
        val free = WatchFace.await<Long?>(10_000) { done ->
            jl.getWatchSysLeftSize(object : OnWatchOpCallback<Long> {
                override fun onSuccess(result: Long?) = done(result)
                override fun onFailed(error: BaseError?) = done(null)
            })
        }
        WatchManager.log("Esferas JL: ${all.joinToString { "${it.name}(${it.size} B${if (it.inUse) ", en uso" else ""})" }} · libre: ${free ?: "?"} B")
        return all to free
    }

    fun backupDir(context: Context) = File(context.filesDir, "esferas_copia").apply { mkdirs() }

    /** Descarga una esfera del reloj al telefono. Devuelve el archivo o un texto de error. */
    suspend fun backup(context: Context, dial: Dial, onProgress: (Int) -> Unit): Pair<File?, String> {
        val handlers = listOfNotNull(
            runCatching { DeviceChoseUtil.getTargetDevFlash2First()?.devHandler }.getOrNull(),
            runCatching { DeviceChoseUtil.getTargetDev()?.devHandler }.getOrNull(),
        ).distinct()
        if (handlers.isEmpty()) return null to "El reloj no indicó dónde guarda las esferas"
        val out = File(backupDir(context), dial.name.trim('/').ifBlank { "esfera" })
        var lastErr = ""
        for (h in handlers) {
            out.delete()
            val err = WatchFace.await<String>(180_000) { done ->
                val task = GetFileByNameTask(jl, GetFileByNameTask.Param(h, out.absolutePath, dial.name.trim('/'), false))
                task.setListener(object : TaskListener {
                    override fun onBegin() {}
                    override fun onProgress(progress: Int) = onProgress(progress)
                    override fun onFinish() = done("")
                    override fun onError(code: Int, msg: String?) = done("error $code ${msg.orEmpty()}")
                    override fun onCancel(code: Int) = done("cancelado $code")
                })
                task.start()
            } ?: "el reloj no respondió"
            if (err.isEmpty() && out.exists() && out.length() > 0) {
                WatchManager.log("Copia de ${dial.name}: ${out.length()} B")
                exportToDownloads(context, out)
                return out to "Copia guardada (${out.length() / 1024} KB)"
            }
            lastErr = err
        }
        WatchManager.log("Copia de ${dial.name} falló: $lastErr")
        return null to "No se pudo copiar: $lastErr"
    }

    /** Guarda una copia extra en Descargas/RelojV45 para que no se pierda aunque borres la app. */
    private suspend fun exportToDownloads(context: Context, f: File) = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return@withContext
        runCatching {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, "esfera_${f.name}.bin")
                put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
                put(MediaStore.Downloads.RELATIVE_PATH, "Download/RelojV45")
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return@runCatching
            context.contentResolver.openOutputStream(uri)?.use { o -> f.inputStream().use { it.copyTo(o) } }
        }
    }

    private val TYPES = mapOf(
        0x01 to "imagen", 0x02 to "secuencia", 0x03 to "estilo", 0x05 to "brújula", 0x07 to "brújula",
        0x32 to "hora", 0x33 to "minuto", 0x34 to "mes", 0x35 to "día", 0x36 to "aguja hora", 0x37 to "aguja min",
        0x38 to "aguja seg", 0x39 to "aguja seg", 0x3B to "segundo", 0x3C to "año", 0x3D to "aguja seg",
        0x3E to "hora decenas", 0x3F to "hora unidades", 0x40 to "min decenas", 0x41 to "min unidades",
        0x42 to "aguja 24h", 0x63 to "día semana", 0x64 to "día semana", 0x65 to "bluetooth", 0x66 to "batería",
        0x67 to "AM/PM", 0x68 to "batería %", 0x6A to "clima", 0x6B to "temperatura", 0x6D to "temperatura",
        0x96 to "pasos", 0x97 to "calorías", 0x98 to "pulso", 0x99 to "distancia", 0x9A to "sueño", 0x9B to "sueño",
        0x9C to "avisos", 0x9D to "gráfica pulso", 0x9E to "oxígeno", 0xA0 to "barra", 0xA1 to "barra", 0xA2 to "barra",
        0xB4 to "zona táctil", 0xE6 to "zona táctil", 0xEA to "fondo de foto",
    )

    /** Lee la cabecera de una esfera JL y la resume (formato publicado por la comunidad). */
    fun analyze(f: File): String {
        val b = runCatching { f.readBytes() }.getOrNull() ?: return "No se pudo leer"
        if (b.size < 28) return "Archivo muy pequeño (${b.size} B)"
        val n = b[0].toInt() and 0xFF
        val magic = String(byteArrayOf(b[2], b[3]), Charsets.ISO_8859_1)
        if (magic != "JL" || b[1].toInt() != 0 || n !in 1..88) {
            val head = b.take(16).joinToString(" ") { "%02X".format(it) }
            return "Formato distinto al conocido. Cabecera: $head"
        }
        fun u16(o: Int) = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)
        var maxW = 0
        var maxH = 0
        val names = mutableListOf<String>()
        for (i in 0 until n) {
            val o = 4 + 24 * i
            if (o + 24 > b.size) break
            val type = b[o].toInt() and 0xFF
            val x = u16(o + 2); val y = u16(o + 4); val w = u16(o + 10); val h = u16(o + 12)
            maxW = maxOf(maxW, x + w); maxH = maxOf(maxH, y + h)
            names += TYPES[type] ?: "0x%02X".format(type)
        }
        return "Formato JL ✓ · ${n} elementos · pantalla ≈ ${maxW}x$maxH · ${names.distinct().joinToString(", ")}"
    }
}
