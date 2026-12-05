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

    @Volatile private var faceBusy = false

    /** Llamado cada minuto por el servicio: tarjetas y cambio de esfera cuando toca. */
    suspend fun tick(context: Context) {
        if (!WatchManager.isConnected) return
        val now = System.currentTimeMillis()
        val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        val inHours = hour in Prefs.chinoFrom until Prefs.chinoTo
        if (Prefs.chinoOn && inHours && now - Prefs.chinoLast >= Prefs.chinoEveryMin * 60_000L - 30_000L && !faceBusy) sendCard()

        val every = Prefs.chinoFaceEveryMin
        if (every <= 0 || faceBusy) return
        val due = if (every >= 1440) {
            val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
            hour >= 7 && Prefs.chinoFaceDay != today
        } else {
            inHours && now - Prefs.chinoFaceLast >= every * 60_000L - 30_000L
        }
        if (!due) return
        faceBusy = true
        try {
            val r = sendFace(context, pick())
            if (r.contains("✓")) {
                Prefs.chinoFaceLast = System.currentTimeMillis()
                Prefs.chinoFaceDay = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
            } else {
                Prefs.chinoFaceLast = System.currentTimeMillis() - (every * 60_000L) / 2 // reintenta a mitad de intervalo
            }
        } finally {
            faceBusy = false
        }
    }

    /**
     * Dibuja la "palabra del dia". En el V45 (pantalla redonda) el reloj pinta encima pasos,
     * hora y fecha en la mitad de abajo, asi que todo lo nuestro va en la mitad de arriba:
     * significado arriba, caracter grande en el centro-arriba y pinyin justo debajo.
     */
    fun faceBitmap(w: Word, width: Int, height: Int, pinyinText: String): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val s = minOf(width, height).toFloat()
        p.shader = android.graphics.RadialGradient(width / 2f, height * 0.35f, s * 0.75f,
            Color.parseColor("#A01818"), Color.parseColor("#120303"), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), p)
        // Mitad de abajo mas oscura para que se lean bien la hora y los pasos del reloj
        p.shader = LinearGradient(0f, height * 0.55f, 0f, height.toFloat(), Color.TRANSPARENT, Color.parseColor("#CC000000"), Shader.TileMode.CLAMP)
        c.drawRect(0f, height * 0.55f, width.toFloat(), height.toFloat(), p)
        p.shader = null
        p.textAlign = Paint.Align.CENTER

        fun fit(text: String, size: Float, maxW: Float) {
            p.textSize = size
            while (p.measureText(text) > maxW && p.textSize > 8f) p.textSize -= 1f
        }

        // Significado (arriba, donde el circulo ya es ancho)
        p.typeface = Typeface.DEFAULT_BOLD
        p.color = Color.parseColor("#FFE082")
        fit(w.es, s * 0.075f, width * 0.62f)
        c.drawText(w.es, width / 2f, height * 0.19f, p)

        // Caracter(es)
        p.color = Color.WHITE
        fit(w.hanzi, s * 0.27f, width * 0.72f)
        c.drawText(w.hanzi, width / 2f, height * 0.44f, p)

        // Pinyin
        p.typeface = Typeface.DEFAULT
        p.color = Color.parseColor("#FFD54F")
        fit(pinyinText, s * 0.085f, width * 0.7f)
        c.drawText(pinyinText, width / 2f, height * 0.545f, p)
        return bmp
    }

    /** Pone la palabra como esfera (usa la esfera de foto). */
    suspend fun sendFace(context: Context, i: Int, onProgress: (String) -> Unit = {}): String {
        if (!WatchManager.isConnected) return "Conecta el reloj primero"
        val w = words[i]
        val (sw, sh) = WatchManager.exclusive { WatchFace.screenSize(context) }
        val bmp = faceBitmap(w, sw, sh, w.pinyin) // en la esfera es imagen: los acentos siempre se ven bien
        val pos = runCatching { WatchFace.TimePos.valueOf(Prefs.faceTimePos) }.getOrDefault(WatchFace.TimePos.ABAJO)
        val r = WatchManager.exclusive { WatchFace.send(context, bmp, pos, Prefs.faceTimeColor, onProgress) }
        if (r.contains("✓")) {
            Prefs.chinoLastWord = i
            WatchManager.log("Chino: esfera con ${w.hanzi}")
        }
        return r
    }
}
