package com.relojv45.app.watch

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import com.inuker.bluetooth.library.connect.response.BleWriteResponse
import com.veepoo.protocol.VPOperateManager
import com.veepoo.protocol.listener.data.ICameraDataListener
import com.veepoo.protocol.listener.data.ICountDownListener
import com.veepoo.protocol.listener.data.IImageMsgPushListener
import com.veepoo.protocol.listener.data.ITextMsgPushListener
import com.veepoo.protocol.listener.data.IUIBaseInfoFormImagePushListener
import com.veepoo.protocol.listener.data.IWorldClockOptListener
import com.veepoo.protocol.model.datas.UIDataImagePush
import com.veepoo.protocol.model.datas.WorldClock
import com.veepoo.protocol.model.enums.ECameraStatus
import com.veepoo.protocol.model.settings.CountDownSetting
import com.veepoo.protocol.util.UiUpdateUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * "Laboratorio": prueba funciones que el reloj no anuncia, por si las tiene igualmente.
 * Cada prueba devuelve un texto con lo que respondio el reloj.
 */
object Lab {
    private val vp get() = VPOperateManager.getInstance()
    private val noop = com.veepoo.protocol.listener.base.IBleWriteResponse { }

    /**
     * El SDK guarda en sus preferencias que funciones dijo tener el reloj y BLOQUEA en el
     * propio telefono las que no anuncio: la orden ni siquiera llega al reloj. Para "forzar"
     * marcamos la funcion como disponible solo durante la prueba y luego la dejamos como estaba.
     */
    private suspend fun <T> forcing(vararg keys: String, block: suspend () -> T): T {
        val ctx = WatchManager.appContextForTasks()
        val before = keys.associateWith { k -> runCatching { com.veepoo.protocol.shareprence.SpUtil.getBoolean(ctx, k, false) }.getOrDefault(false) }
        keys.forEach { k -> runCatching { com.veepoo.protocol.shareprence.SpUtil.saveBoolean(ctx, k, true) } }
        try {
            return block()
        } finally {
            before.forEach { (k, v) -> runCatching { com.veepoo.protocol.shareprence.SpUtil.saveBoolean(ctx, k, v) } }
        }
    }

    const val KEY_COUNTDOWN = "is_have_function_countdown"
    const val KEY_WORLD_CLOCK = "is_have_world_clock"
    const val KEY_TEXT_IMAGE = "is_support_text_image_push"

    private suspend fun guarded(name: String, vararg force: String, block: suspend () -> String): String {
        if (!WatchManager.isConnected) return "Conecta el reloj primero"
        val r = runCatching { WatchManager.exclusive { forcing(*force) { block() } } }.getOrElse { "Error: ${it.message}" }
        WatchManager.log("Laboratorio (forzado) · $name: $r")
        return r
    }

    /** Temporizador de 1 minuto que se muestra en el reloj. */
    suspend fun countdown(seconds: Int = 60) = guarded("Temporizador", KEY_COUNTDOWN) {
        WatchFace.await<String>(8_000) { done ->
            vp.settingCountDown(noop, CountDownSetting(seconds, true, true), ICountDownListener { d ->
                done(if (d != null && d.isOprateSuccess) "✅ ¡Funciona! Mira el reloj: temporizador de ${seconds / 60} min" else "❌ El reloj respondió pero no lo aceptó")
            })
        } ?: "❌ Forzado y el reloj no respondió: no tiene temporizador"
    }

    private fun worldListener(done: (String) -> Unit) = object : IWorldClockOptListener {
        override fun onWorldClockReadSuccess(list: List<WorldClock>, crc: Int) = done("read:${list.size}")
        override fun onWorldClockOptSuccess(opt: IWorldClockOptListener.WorldClockOpt, crc: Int) = done("ok")
        override fun onWorldClockOptFailed(opt: IWorldClockOptListener.WorldClockOpt) = done("fail")
    }

    /** Anade un reloj mundial (zona en cuartos de hora respecto a UTC). */
    suspend fun worldClock(city: String = "Madrid", quarterHours: Int = 4) = guarded("Reloj mundial", KEY_WORLD_CLOCK) {
        val read = WatchFace.await<String>(8_000) { done ->
            vp.readWorldClock(-1, BleWriteResponse { }, worldListener(done))
        } ?: return@guarded "❌ Forzado y el reloj no respondió: no tiene reloj mundial"
        val n = read.removePrefix("read:").toIntOrNull() ?: 0
        val r = WatchFace.await<String>(8_000) { done ->
            vp.addWorldClock(WorldClock(n + 1, quarterHours, city, ""), BleWriteResponse { }, worldListener(done))
        }
        if (r == "ok") "✅ ¡Funciona! Añadido \"$city\" al reloj mundial" else "❌ El reloj leyó la lista pero no aceptó añadir ciudades"
    }

    /** Envia un texto largo "push" (distinto de las notificaciones). */
    suspend fun textPush(text: String = "Hola desde tu app 👋") = guarded("Texto push", KEY_TEXT_IMAGE) {
        WatchFace.await<String>(8_000) { done ->
            vp.pushTextMsg(text, BleWriteResponse { }, object : ITextMsgPushListener {
                override fun onTextMsgPushSuccess() = done("✅ ¡Funciona! Mira el reloj")
                override fun onTextMsgPushFailed() = done("❌ El reloj lo rechazó")
                override fun onFunctionNotSupport() = done("❌ El SDK siguió bloqueándolo")
            })
        } ?: "❌ Forzado y el reloj no respondió"
    }

    private fun testImage(w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), Color.parseColor("#3DDC84"), Color.parseColor("#40C4FF"), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        p.shader = null
        p.color = Color.WHITE
        p.textAlign = Paint.Align.CENTER
        p.textSize = w / 7f
        c.drawText("¡Hola!", w / 2f, h / 2f, p)
        p.textSize = w / 14f
        c.drawText("Reloj V45", w / 2f, h / 2f + w / 8f, p)
        return bmp
    }

    /** Envia una imagen al reloj como mensaje (si el reloj admite "imagenes en avisos"). */
    suspend fun imagePush(context: Context, photo: Bitmap? = null) = guarded("Imagen push", KEY_TEXT_IMAGE) {
        val ui = UiUpdateUtil.getInstance()
        runCatching { ui.init(context.applicationContext) }
        val info = WatchFace.await<UIDataImagePush>(8_000) { done ->
            ui.getImagePushUiInfo(IUIBaseInfoFormImagePushListener { done(it) })
        }
        // Si el reloj no dice el tamano, usamos el de su pantalla (el mismo de la esfera con foto).
        val (sw, sh) = WatchFace.screenSize(context)
        val w = info?.width?.takeIf { it > 0 } ?: sw
        val h = info?.height?.takeIf { it > 0 } ?: sh
        WatchManager.log("Laboratorio · imagen: tamaño ${w}x$h (${if (info == null) "el reloj no dijo tamaño" else "dicho por el reloj"})")
        val img = photo?.let { Bitmap.createScaledBitmap(it, w, h, true) } ?: testImage(w, h)
        val f = File(context.cacheDir, "push_${System.currentTimeMillis()}.png")
        withContext(Dispatchers.IO) { f.outputStream().use { img.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        WatchFace.await<String>(120_000) { done ->
            vp.pushImageMsg(f.absolutePath, object : IImageMsgPushListener {
                override fun onImageMsgPushSuccess() = done("✅ ¡Funciona! Imagen ${w}x$h enviada al reloj")
                override fun onImageMsgPushProgress(a: Int, b: Int, progress: Int) {}
                override fun onImageMsgPushFailed(code: IImageMsgPushListener.ErrorCode?) = done(
                    if (code == IImageMsgPushListener.ErrorCode.FUNCTION_NOT_SUPPORT) "❌ El SDK siguió bloqueándolo" else "❌ El reloj lo rechazó: $code"
                )
            })
        } ?: "❌ El reloj no respondió a tiempo"
    }

    /** Abre la camara remota en el reloj. */
    suspend fun camera() = guarded("Cámara") {
        val r = WatchFace.await<ECameraStatus>(8_000) { done ->
            vp.startCamera(noop, ICameraDataListener { done(it) })
        }
        when (r) {
            ECameraStatus.OPEN_SUCCESS, ECameraStatus.DEVICE_OPEN_SUCCESS ->
                "✅ ¡Funciona! El reloj muestra el botón de cámara (se cierra solo en 20 s)"
            null -> "❌ El reloj no respondió"
            else -> "❌ Respuesta: $r"
        }.also {
            if (r != null) {
                kotlinx.coroutines.delay(20_000)
                runCatching { vp.stopCamera(noop, ICameraDataListener { }) }
            }
        }
    }
}
