package com.relojv45.app.service

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.relojv45.app.watch.WatchManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Pronuncia palabras en chino con la voz del telefono. "En el reloj" manda el audio al
 * altavoz del reloj usando su conexion Bluetooth de llamadas (como si fuera una llamada).
 */
object ChineseVoice {
    private var tts: TextToSpeech? = null
    @Volatile private var ready = false
    @Volatile private var hasChinese = false

    private suspend fun engine(context: Context): TextToSpeech? {
        tts?.let { if (ready) return it }
        val ok = withTimeoutOrNull(8_000) {
            suspendCancellableCoroutine { cont ->
                tts = TextToSpeech(context.applicationContext) { st ->
                    ready = st == TextToSpeech.SUCCESS
                    if (ready) {
                        val r = tts?.setLanguage(Locale.SIMPLIFIED_CHINESE) ?: TextToSpeech.LANG_NOT_SUPPORTED
                        hasChinese = r >= TextToSpeech.LANG_AVAILABLE
                        tts?.setSpeechRate(0.8f)
                    }
                    if (cont.isActive) cont.resume(ready)
                }
            }
        } ?: false
        return if (ok) tts else null
    }

    /** Abre la pantalla para descargar la voz china del motor de voz. */
    fun installChineseVoice(context: Context) {
        runCatching {
            context.startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private suspend fun say(t: TextToSpeech, text: String, usage: Int): Boolean {
        t.setAudioAttributes(
            AudioAttributes.Builder().setUsage(usage).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        )
        val id = "w${System.nanoTime()}"
        return withTimeoutOrNull(15_000) {
            suspendCancellableCoroutine { cont ->
                t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) { if (utteranceId == id && cont.isActive) cont.resume(true) }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) { if (utteranceId == id && cont.isActive) cont.resume(false) }
                })
                t.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
            }
        } ?: false
    }

    /**
     * Dice la palabra. onWatch = true la manda al altavoz del reloj.
     * Devuelve un texto con el resultado para mostrar.
     */
    suspend fun speak(context: Context, hanzi: String, onWatch: Boolean): String {
        val t = engine(context) ?: return "El teléfono no tiene motor de voz"
        if (!hasChinese) {
            installChineseVoice(context)
            return "Falta la voz en chino: se abrió la pantalla para descargarla (Chino mandarín). Descárgala y vuelve a probar."
        }
        if (!onWatch) {
            return if (say(t, hanzi, AudioAttributes.USAGE_MEDIA)) "🔊 Reproducido en el teléfono" else "No se pudo reproducir"
        }
        val am = context.getSystemService(AudioManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val sco = am.availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
            if (sco != null) {
                val routed = runCatching { am.setCommunicationDevice(sco) }.getOrDefault(false)
                if (routed) {
                    delay(1_500) // el enlace de audio Bluetooth tarda un poco en abrirse
                    val ok = say(t, hanzi, AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    delay(400)
                    runCatching { am.clearCommunicationDevice() }
                    WatchManager.log("Chino: voz en el reloj (${sco.productName}) ${if (ok) "✓" else "falló"}")
                    return if (ok) "⌚🔊 Reproducido en el reloj" else "El reloj no reprodujo el audio"
                }
            }
        }
        // Si el reloj esta conectado como altavoz de musica (A2DP), el audio normal ya sale por el.
        val a2dp = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
        if (a2dp != null) {
            val ok = say(t, hanzi, AudioAttributes.USAGE_MEDIA)
            return if (ok) "⌚🔊 Reproducido por ${a2dp.productName}" else "No se pudo reproducir"
        }
        return "El audio del reloj no está conectado. Pulsa \"Conectar audio del reloj\" (abajo) y vuelve a probar."
    }
}
