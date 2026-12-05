package com.relojv45.app.watch

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import com.inuker.bluetooth.library.jieli.dial.JLWatchFaceManager
import com.inuker.bluetooth.library.jieli.response.RcspAuthResponse
import com.jieli.jl_fatfs.model.FatFile
import com.jieli.jl_rcsp.model.base.BaseError
import com.veepoo.protocol.VPOperateManager
import com.veepoo.protocol.customui.WatchUIType
import com.veepoo.protocol.listener.data.IUIBaseInfoFormCustomListener
import com.veepoo.protocol.listener.data.IUiUpdateListener
import com.veepoo.protocol.model.datas.UICustomSetData
import com.veepoo.protocol.model.datas.UIDataCustom
import com.veepoo.protocol.model.enums.EUIFromType
import com.veepoo.protocol.model.enums.EUiUpdateError
import com.veepoo.protocol.model.enums.EWatchUIElementPosition
import com.veepoo.protocol.model.enums.EWatchUIElementType
import com.veepoo.protocol.util.UiUpdateUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/**
 * Esfera con foto propia. Los relojes de Veepoo usan dos tipos de chip:
 * - Jieli (JL): se envia un PNG del tamano de la pantalla y el SDK lo convierte.
 * - Veepoo "custom UI": se envia la imagen convertida por WatchUIType y luego se elige posicion y color de la hora.
 */
object WatchFace {
    private val vp get() = VPOperateManager.getInstance()

    enum class TimePos(val label: String, val sdk: EWatchUIElementPosition) {
        ARRIBA("Arriba", EWatchUIElementPosition.CENTER_TOP),
        CENTRO("Centro", EWatchUIElementPosition.CENTER_CENTER),
        ABAJO("Abajo", EWatchUIElementPosition.CENTER_BOTTOM),
    }

    internal suspend fun <T> await(timeoutMs: Long, block: (done: (T) -> Unit) -> Unit): T? =
        withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine<T> { cont ->
                val fired = AtomicBoolean(false)
                block { v -> if (fired.compareAndSet(false, true) && cont.isActive) cont.resume(v) }
            }
        }

    /** Carga la foto elegida (respetando la rotacion) reducida a un tamano manejable. */
    suspend fun load(context: Context, uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
                    val max = maxOf(info.size.width, info.size.height)
                    if (max > 1200) d.setTargetSampleSize(max / 1200)
                    d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            } else {
                val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            }
        }.getOrNull()
    }

    private fun centerCrop(src: Bitmap, w: Int, h: Int): Bitmap {
        val scale = maxOf(w.toFloat() / src.width, h.toFloat() / src.height)
        val sw = (src.width * scale).toInt().coerceAtLeast(w)
        val sh = (src.height * scale).toInt().coerceAtLeast(h)
        val scaled = Bitmap.createScaledBitmap(src, sw, sh, true)
        return Bitmap.createBitmap(scaled, (sw - w) / 2, (sh - h) / 2, w, h)
    }

    /**
     * Envia la foto como esfera. [onProgress] recibe textos de estado.
     * Devuelve un mensaje final para mostrar.
     */
    @Volatile private var lastSize: Pair<Int, Int>? = null

    /** Manda solo la posicion y el color de la hora. Devuelve true si el reloj respondio. */
    private suspend fun applyStyle(info: UIDataCustom?, type: WatchUIType?, pos: TimePos, color: Int): Boolean {
        val ui = UiUpdateUtil.getInstance()
        val pos2 = if (type == null || runCatching { type.isSupportPosition(pos.sdk) }.getOrDefault(true)) pos.sdk
            else (info?.timePosition ?: EWatchUIElementPosition.CENTER_CENTER)
        val r = await<UIDataCustom>(10_000) { done ->
            ui.setCustomWacthUi(
                UICustomSetData(false, pos2, info?.upTimeType ?: EWatchUIElementType.DATE_STYLE_1, info?.downTimeType ?: EWatchUIElementType.STEP, color and 0xFFFFFF),
                IUIBaseInfoFormCustomListener { done(it) },
            )
        }
        WatchManager.log("Estilo de la hora (${pos.label}, #%06X): ${r ?: "sin respuesta"}".format(color and 0xFFFFFF))
        return r != null
    }

    /** Cambia solo el color/posicion de la hora, sin volver a mandar la foto. */
    suspend fun restyle(context: Context, pos: TimePos, color: Int): String {
        if (!WatchManager.isConnected) return "Conecta el reloj primero"
        val ui = UiUpdateUtil.getInstance()
        runCatching { ui.init(context.applicationContext) }
        val info = await<UIDataCustom>(8_000) { done ->
            ui.getCustomWatchUiInfo(IUIBaseInfoFormCustomListener { done(it) })
        }
        val type = info?.customUIType?.let { runCatching { WatchUIType.getInstance(it) }.getOrNull() }
        return if (applyStyle(info, type, pos, color)) "El reloj recibió el color. Mira la hora en el reloj."
        else "El reloj no respondió al cambio de color."
    }

    /** Tamano de la pantalla del reloj (ancho x alto). 240x284 si el reloj no lo dice. */
    suspend fun screenSize(context: Context): Pair<Int, Int> {
        lastSize?.let { return it }
        val ui = UiUpdateUtil.getInstance()
        runCatching { ui.init(context.applicationContext) }
        val info = await<UIDataCustom>(8_000) { done ->
            ui.getCustomWatchUiInfo(IUIBaseInfoFormCustomListener { done(it) })
        }
        val type = info?.customUIType?.let { runCatching { WatchUIType.getInstance(it) }.getOrNull() }
        val fallback = if (isRound()) 360 to 360 else 240 to 284
        val w = type?.bigBitmapWidth?.takeIf { it > 0 } ?: return fallback
        val h = type.bigBitmapHeight.takeIf { it > 0 } ?: return fallback
        return (w to h).also { lastSize = it }
    }

    /** Relojes con chip JieLi como el V45: pantalla redonda (la foto se manda cuadrada). */
    fun isRound(): Boolean = runCatching { vp.isJLDevice }.getOrDefault(false)

    suspend fun send(
        context: Context,
        photo: Bitmap,
        pos: TimePos,
        color: Int,
        onProgress: (String) -> Unit,
    ): String {
        if (!WatchManager.isConnected) return "Conecta el reloj primero"
        val ui = UiUpdateUtil.getInstance()
        runCatching { ui.init(context.applicationContext) }

        onProgress("Leyendo el tamaño de la pantalla del reloj…")
        val info = await<UIDataCustom>(10_000) { done ->
            ui.getCustomWatchUiInfo(IUIBaseInfoFormCustomListener { done(it) })
        }
        val type = info?.customUIType?.let { runCatching { WatchUIType.getInstance(it) }.getOrNull() }
        val w = type?.bigBitmapWidth?.takeIf { it > 0 } ?: if (isRound()) 360 else 240
        val h = type?.bigBitmapHeight?.takeIf { it > 0 } ?: if (isRound()) 360 else 284
        if (type != null) lastSize = w to h
        WatchManager.log("Pantalla del reloj: ${w}x$h (${info?.customUIType ?: "desconocida"}) · JL=${runCatching { vp.isJLDevice }.getOrDefault(false)}")
        val cropped = centerCrop(photo, w, h)

        return if (runCatching { vp.isJLDevice }.getOrDefault(false)) {
            val r = sendJL(context, cropped, onProgress)
            if (r.contains("✓")) {
                // El chip JL no recibe color/posicion con la foto: probamos a mandarlos aparte.
                onProgress("Aplicando posición y color de la hora…")
                val styled = applyStyle(info, type, pos, color)
                WatchManager.log("Esfera JL · estilo de la hora: ${if (styled) "el reloj respondió" else "sin respuesta"}")
            }
            r
        } else if (runCatching { ui.isSupportChangeCustomUi }.getOrDefault(false) && type != null) {
            sendCustom(context, ui, type, info, cropped, pos, color, onProgress)
        } else {
            "Tu reloj no admite esferas con foto"
        }
    }

    private suspend fun sendJL(context: Context, img: Bitmap, onProgress: (String) -> Unit): String {
        val file = File(context.cacheDir, "esfera_${System.currentTimeMillis()}.png")
        withContext(Dispatchers.IO) { file.outputStream().use { img.compress(Bitmap.CompressFormat.PNG, 100, it) } }

        onProgress("Autorizando con el reloj…")
        await<Boolean>(15_000) { done ->
            vp.startJLDeviceAuth(object : RcspAuthResponse {
                override fun onRcspAuthStart() {}
                override fun onRcspAuthSuccess() = done(true)
                override fun onRcspAuthFailed() = done(false)
            })
        }

        if (!runCatching { vp.isJLSDKFileSystemInit }.getOrDefault(true)) {
            onProgress("Leyendo las esferas del reloj…")
            await<Boolean>(30_000) { done ->
                vp.listJLWatchList(object : JLWatchFaceManager.OnWatchDialInfoGetListener {
                    override fun onGettingWatchDialInfo() {}
                    override fun onWatchDialInfoGetStart() {}
                    override fun onWatchDialInfoGetComplete() = done(true)
                    override fun onWatchDialInfoGetSuccess(system: MutableList<FatFile>?, server: MutableList<FatFile>?, pic: FatFile?) = done(true)
                    override fun onWatchDialInfoGetFailed(error: BaseError?) = done(false)
                })
            }
        }

        onProgress("Enviando la foto al reloj… 0%")
        val result = await<String>(240_000) { done ->
            vp.setJLWatchPhotoDial(file.absolutePath, object : JLWatchFaceManager.JLTransferPicDialListener {
                override fun onLowPower() = done("Batería del reloj baja: cárgalo y reintenta")
                override fun onJLTransferPicDialStart() {}
                override fun onTransferPicDialProgress(progress: Int) = onProgress("Enviando la foto al reloj… $progress%")
                override fun onScaleBGPFileTransferComplete() {}
                override fun onAIPreviewTransferComplete() {}
                override fun onBigBGPFileTransferComplete() {}
                override fun onTransferComplete() = done("¡Esfera con tu foto puesta! ✓")
                override fun onTransferError(code: Int, msg: String?) = done("Error al enviar ($code): ${msg.orEmpty()}")
            })
        } ?: "El reloj no respondió a tiempo"
        WatchManager.log("Esfera con foto (JL): $result")
        return result
    }

    private suspend fun sendCustom(
        context: Context,
        ui: UiUpdateUtil,
        type: WatchUIType,
        info: UIDataCustom?,
        img: Bitmap,
        pos: TimePos,
        color: Int,
        onProgress: (String) -> Unit,
    ): String {
        onProgress("Preparando la imagen…")
        val stream = withContext(Dispatchers.Default) { type.getSendInputStream(context.applicationContext, img) }
        onProgress("Enviando la foto al reloj… 0%")
        val result = await<String>(240_000) { done ->
            ui.startSetUiStream(EUIFromType.CUSTOM, stream, object : IUiUpdateListener {
                override fun onUiUpdateStart() {}
                override fun onStartClearCache(sum: Int) = onProgress("Preparando la memoria del reloj…")
                override fun onClearCacheProgress(current: Int, sum: Int, progress: Int) = onProgress("Preparando la memoria del reloj… $progress%")
                override fun onFinishClearCache() {}
                override fun onUiUpdateProgress(current: Int, sum: Int, progress: Int) = onProgress("Enviando la foto al reloj… $progress%")
                override fun onUiUpdateSuccess() = done("ok")
                override fun onUiUpdateFail(e: EUiUpdateError?) = done("Error al enviar: $e")
            })
        } ?: "El reloj no respondió a tiempo"
        if (result != "ok") {
            WatchManager.log("Esfera con foto: $result")
            return result
        }
        // Activa la esfera personalizada con la hora donde elegiste y en el color elegido
        onProgress("Aplicando posición y color de la hora…")
        applyStyle(info, type, pos, color)
        WatchManager.log("Esfera con foto (custom) puesta")
        return "¡Esfera con tu foto puesta! ✓"
    }
}
