package com.relojv45.app.ui.screens

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.relojv45.app.watch.WatchFace

/** Estado del recorte: zoom (>= 1, sobre "llenar el marco") y desplazamiento en pixeles del marco. */
class CropState {
    var zoom by mutableFloatStateOf(1f)
    var offset by mutableStateOf(Offset.Zero)
    var frame by mutableStateOf(IntSize.Zero)

    fun reset() {
        zoom = 1f
        offset = Offset.Zero
    }

    private fun scaleFor(bmp: Bitmap): Float {
        if (frame.width <= 0 || frame.height <= 0) return 1f
        val base = maxOf(frame.width.toFloat() / bmp.width, frame.height.toFloat() / bmp.height)
        return base * zoom
    }

    fun clamp(bmp: Bitmap) {
        val s = scaleFor(bmp)
        val maxX = ((bmp.width * s - frame.width) / 2f).coerceAtLeast(0f)
        val maxY = ((bmp.height * s - frame.height) / 2f).coerceAtLeast(0f)
        offset = Offset(offset.x.coerceIn(-maxX, maxX), offset.y.coerceIn(-maxY, maxY))
    }

    /** Esquina superior izquierda y tamano de la imagen dibujada dentro del marco. */
    fun placement(bmp: Bitmap): Pair<Offset, Pair<Float, Float>> {
        val s = scaleFor(bmp)
        val dw = bmp.width * s
        val dh = bmp.height * s
        return Offset((frame.width - dw) / 2f + offset.x, (frame.height - dh) / 2f + offset.y) to (dw to dh)
    }

    /** Devuelve exactamente la parte de la foto que se ve en el marco. */
    fun crop(bmp: Bitmap): Bitmap {
        if (frame.width <= 0 || frame.height <= 0) return bmp
        val s = scaleFor(bmp)
        val (tl, _) = placement(bmp)
        val x = (-tl.x / s).toInt().coerceIn(0, bmp.width - 1)
        val y = (-tl.y / s).toInt().coerceIn(0, bmp.height - 1)
        val w = (frame.width / s).toInt().coerceIn(1, bmp.width - x)
        val h = (frame.height / s).toInt().coerceIn(1, bmp.height - y)
        return Bitmap.createBitmap(bmp, x, y, w, h)
    }
}

fun rotate90(bmp: Bitmap): Bitmap =
    Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(90f) }, true)

/**
 * Marco con la forma de la pantalla del reloj: pellizca para hacer zoom y arrastra para mover.
 * Muestra una hora de ejemplo en la posicion y color elegidos.
 */
@Composable
fun PhotoCropper(
    bmp: Bitmap,
    state: CropState,
    aspect: Float,
    timePos: WatchFace.TimePos,
    timeColor: Int,
    round: Boolean = false,
) {
    val image: ImageBitmap = remember(bmp) { bmp.asImageBitmap() }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .fillMaxWidth(0.72f)
                .aspectRatio(aspect)
                .clip(if (round) androidx.compose.foundation.shape.CircleShape else RoundedCornerShape(28.dp))
                .border(3.dp, MaterialTheme.colorScheme.outline, if (round) androidx.compose.foundation.shape.CircleShape else RoundedCornerShape(28.dp))
                .onSizeChanged { state.frame = it; state.clamp(bmp) }
                .pointerInput(bmp) {
                    detectTransformGestures { _, pan, zoomChange, _ ->
                        state.zoom = (state.zoom * zoomChange).coerceIn(1f, 6f)
                        state.offset += pan
                        state.clamp(bmp)
                    }
                },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val (tl, size) = state.placement(bmp)
                drawImage(
                    image = image,
                    srcOffset = IntOffset.Zero,
                    srcSize = IntSize(image.width, image.height),
                    dstOffset = IntOffset(tl.x.toInt(), tl.y.toInt()),
                    dstSize = IntSize(size.first.toInt(), size.second.toInt()),
                )
            }
            val align = when (timePos) {
                WatchFace.TimePos.ARRIBA -> Alignment.TopCenter
                WatchFace.TimePos.CENTRO -> Alignment.Center
                WatchFace.TimePos.ABAJO -> Alignment.BottomCenter
            }
            Text(
                "10:08",
                color = Color(0xFF000000.toInt() or timeColor),
                fontSize = 40.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.align(align).padding(18.dp),
            )
        }
    }
}
