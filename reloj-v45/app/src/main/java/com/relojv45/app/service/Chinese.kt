package com.relojv45.app.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import com.relojv45.app.data.ChineseWords
import com.relojv45.app.data.Prefs
import com.relojv45.app.data.Word
import com.relojv45.app.watch.WatchFace
import com.relojv45.app.watch.WatchManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Estudiar chino con el reloj: tarjetas (palabra -> significado) que llegan como aviso,
 * con repaso espaciado, y una esfera con la "palabra del dia".
 */
object Chinese {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val words get() = ChineseWords.HSK1

    fun pinyin(w: Word) = if (Prefs.chinoToneNumbers) ChineseWords.toneNumbers(w.pinyin) else w.pinyin

    fun learnedCount() = words.indices.count { Prefs.chinoBox(it) >= 3 }

    /** Elige la siguiente palabra: las nuevas o falladas salen mas a menudo. */
    fun pick(): Int {
        val last = Prefs.chinoLastWord
        val weights = words.indices.map { i ->
            if (i == last) 0 else when (Prefs.chinoBox(i)) { 0 -> 8; 1 -> 4; 2 -> 2; 3 -> 1; else -> 0 }
        }
        val total = weights.sum()
        if (total == 0) return words.indices.random()
        var r = (0 until total).random()
        weights.forEachIndexed { i, w -> if (r < w) return i; r -= w }
        return 0
    }

    /** Manda una tarjeta al reloj. En modo pregunta, el significado llega 1 minuto despues. */
    fun sendCard(i: Int = pick()) {
        val w = words[i]
        Prefs.chinoLastWord = i
        Prefs.chinoLast = System.currentTimeMillis()
        val han = if (Prefs.chinoHanziAvisos) "${w.hanzi} " else ""
        if (Prefs.chinoQuiz) {
            WatchManager.sendTextAsync("Chino", "¿Qué significa? $han${pinyin(w)}")
            scope.launch {
                delay(60_000)
                WatchManager.sendTextAsync("Chino", "$han${pinyin(w)} = ${w.es}")
            }
        } else {
            WatchManager.sendTextAsync("Chino", "$han${pinyin(w)} = ${w.es}")
        }
        WatchManager.log("Chino: tarjeta ${w.hanzi} (${w.es})")
    }

    /** Manda 3 avisos de prueba para ver que letras muestra el reloj. */
    fun fontTest() {
        scope.launch {
            WatchManager.sendTextAsync("Prueba 1", "Acentos: nǐ hǎo, xiè xie")
            delay(6_000)
            WatchManager.sendTextAsync("Prueba 2", "Numeros: ni3 hao3, xie4 xie5")
            delay(6_000)
            WatchManager.sendTextAsync("Prueba 3", "Chino: 你好 谢谢")
        }
    }

    /** Marca la ultima palabra como sabida o no (repaso espaciado). */
    fun answer(i: Int, knew: Boolean) {
        Prefs.setChinoBox(i, if (knew) Prefs.chinoBox(i) + 1 else 0)
    }

    /** Llamado cada 15 min por las tareas automaticas. */
    suspend fun tick(context: Context) {
        val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        if (Prefs.chinoOn && hour in Prefs.chinoFrom until Prefs.chinoTo &&
            System.currentTimeMillis() - Prefs.chinoLast >= Prefs.chinoEveryMin * 60_000L - 60_000L
        ) sendCard()

        if (Prefs.chinoFaceDaily && hour >= 7) {
            val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
            if (Prefs.chinoFaceDay != today) {
                val r = sendFace(context, pick())
                if (r.contains("✓")) Prefs.chinoFaceDay = today
            }
        }
    }

    /** Dibuja la "palabra del dia" del tamano de la pantalla del reloj. */
    fun faceBitmap(w: Word, width: Int, height: Int, pinyinText: String): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 0f, height.toFloat(), Color.parseColor("#7A0A0A"), Color.parseColor("#1A0505"), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), p)
        p.shader = null
        p.textAlign = Paint.Align.CENTER

        p.color = Color.parseColor("#FFD54F")
        p.textSize = width / 13f
        c.drawText("中文 · palabra del día", width / 2f, height * 0.11f, p)

        p.color = Color.WHITE
        p.typeface = Typeface.DEFAULT_BOLD
        val n = w.hanzi.length
        p.textSize = (width * 0.8f / n).coerceAtMost(width * 0.42f)
        c.drawText(w.hanzi, width / 2f, height * 0.42f, p)

        p.typeface = Typeface.DEFAULT
        p.color = Color.parseColor("#FFD54F")
        p.textSize = width / 9f
        c.drawText(pinyinText, width / 2f, height * 0.56f, p)

        p.color = Color.parseColor("#EEEEEE")
        p.textSize = width / 11f
        var size = p.textSize
        while (p.measureText(w.es) > width * 0.92f && size > 10f) { size -= 1f; p.textSize = size }
        c.drawText(w.es, width / 2f, height * 0.66f, p)
        return bmp
    }

    /** Pone la palabra como esfera (usa la esfera de foto). */
    suspend fun sendFace(context: Context, i: Int, onProgress: (String) -> Unit = {}): String {
        if (!WatchManager.isConnected) return "Conecta el reloj primero"
        val w = words[i]
        val (sw, sh) = WatchManager.exclusive { WatchFace.screenSize(context) }
        val bmp = faceBitmap(w, sw, sh, pinyin(w))
        val pos = runCatching { WatchFace.TimePos.valueOf(Prefs.faceTimePos) }.getOrDefault(WatchFace.TimePos.ABAJO)
        val r = WatchManager.exclusive { WatchFace.send(context, bmp, pos, Prefs.faceTimeColor, onProgress) }
        if (r.contains("✓")) {
            Prefs.chinoLastWord = i
            WatchManager.log("Chino: esfera con ${w.hanzi}")
        }
        return r
    }
}
