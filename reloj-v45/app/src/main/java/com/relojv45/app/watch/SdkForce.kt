package com.relojv45.app.watch

import com.veepoo.protocol.shareprence.SpUtil

/**
 * El SDK guarda en sus preferencias que funciones dijo tener el reloj y BLOQUEA en el propio
 * telefono las que no anuncio: la orden ni siquiera llega al reloj. Para "forzar" marcamos la
 * funcion como disponible solo durante la llamada y despues la dejamos como estaba.
 */
object SdkForce {
    const val COUNTDOWN = "is_have_function_countdown"
    const val WORLD_CLOCK = "is_have_world_clock"
    const val TEXT_IMAGE = "is_support_text_image_push"
    const val SCREEN_LIGHT = "is_have_function_screenlight"
    const val SCREEN_TIME = "is_have_function_screen_time"

    suspend fun <T> forcing(vararg keys: String, block: suspend () -> T): T {
        if (keys.isEmpty()) return block()
        val ctx = WatchManager.appContextForTasks()
        val before = keys.associateWith { k -> runCatching { SpUtil.getBoolean(ctx, k, false) }.getOrDefault(false) }
        keys.forEach { k -> runCatching { SpUtil.saveBoolean(ctx, k, true) } }
        try {
            return block()
        } finally {
            before.forEach { (k, v) -> runCatching { SpUtil.saveBoolean(ctx, k, v) } }
        }
    }
}
