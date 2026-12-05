package com.relojv45.app.service

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import android.view.KeyEvent

/** Controla la musica del telefono (Spotify, YouTube Music…) con los botones del reloj. */
object MediaBridge {
    fun next(c: Context) = key(c, KeyEvent.KEYCODE_MEDIA_NEXT)
    fun previous(c: Context) = key(c, KeyEvent.KEYCODE_MEDIA_PREVIOUS)
    fun playPause(c: Context) = key(c, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
    fun pause(c: Context) = key(c, KeyEvent.KEYCODE_MEDIA_PAUSE)
    fun play(c: Context) = key(c, KeyEvent.KEYCODE_MEDIA_PLAY)
    fun volumeUp(c: Context) = volume(c, AudioManager.ADJUST_RAISE)
    fun volumeDown(c: Context) = volume(c, AudioManager.ADJUST_LOWER)

    private fun key(c: Context, code: Int) {
        val am = c.getSystemService(AudioManager::class.java) ?: return
        val t = SystemClock.uptimeMillis()
        am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0))
        am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0))
    }

    private fun volume(c: Context, dir: Int) {
        c.getSystemService(AudioManager::class.java)
            ?.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, AudioManager.FLAG_SHOW_UI)
    }

    fun volumePercent(c: Context): Int {
        val am = c.getSystemService(AudioManager::class.java) ?: return 50
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return am.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max
    }
}
