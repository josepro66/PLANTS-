package com.relojv45.app.watch

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.relojv45.app.data.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Album de fotos para la esfera. El reloj solo guarda UNA foto a la vez, asi que la app
 * va cambiandola: a mano ("siguiente") o sola cada cierto tiempo.
 */
object Album {
    private val _photos = MutableStateFlow<List<File>>(emptyList())
    val photos: StateFlow<List<File>> = _photos

    private fun dir(context: Context) = File(context.filesDir, "album").apply { mkdirs() }

    fun refresh(context: Context) {
        _photos.value = dir(context).listFiles { f -> f.name.endsWith(".png") }?.sortedBy { it.name } ?: emptyList()
    }

    /** Guarda una foto ya recortada (se reduce para no ocupar mucho). */
    suspend fun add(context: Context, bmp: Bitmap) = withContext(Dispatchers.IO) {
        val max = 720
        val scale = minOf(1f, max.toFloat() / maxOf(bmp.width, bmp.height))
        val img = if (scale < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true) else bmp
        File(dir(context), "foto_${System.currentTimeMillis()}.png").outputStream().use { img.compress(Bitmap.CompressFormat.PNG, 100, it) }
        refresh(context)
    }

    fun remove(context: Context, f: File) {
        f.delete()
        refresh(context)
    }

    suspend fun thumbnail(f: File): Bitmap? = withContext(Dispatchers.IO) {
        runCatching { BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = 4 }) }.getOrNull()
    }

    /** Pone en el reloj la siguiente foto del album. */
    suspend fun next(context: Context, onProgress: (String) -> Unit = {}): String {
        refresh(context)
        val list = _photos.value
        if (list.isEmpty()) return "El álbum está vacío: guarda alguna foto primero"
        if (!WatchManager.isConnected) return "Conecta el reloj primero"
        val i = (Prefs.albumIndex + 1).mod(list.size)
        val bmp = withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(list[i].absolutePath) }.getOrNull() }
            ?: return "No se pudo abrir la foto ${i + 1}"
        val pos = runCatching { WatchFace.TimePos.valueOf(Prefs.faceTimePos) }.getOrDefault(WatchFace.TimePos.CENTRO)
        val r = WatchManager.exclusive { WatchFace.send(context, bmp, pos, Prefs.faceTimeColor, onProgress) }
        if (r.contains("✓")) {
            Prefs.albumIndex = i
            Prefs.albumLastChange = System.currentTimeMillis()
            WatchManager.log("Álbum: puesta la foto ${i + 1} de ${list.size}")
            return "Foto ${i + 1} de ${list.size} puesta ✓"
        }
        return r
    }

    /** Llamado por las tareas automaticas: cambia la foto si ya toca. */
    suspend fun maybeRotate(context: Context) {
        val every = Prefs.albumEveryMin
        if (every <= 0) return
        refresh(context)
        if (_photos.value.size < 2) return
        if (System.currentTimeMillis() - Prefs.albumLastChange < every * 60_000L) return
        next(context)
    }
}
