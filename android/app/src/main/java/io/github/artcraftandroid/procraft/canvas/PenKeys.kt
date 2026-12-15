package io.github.artcraftandroid.procraft.canvas

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent

/** A device named as a pen, as a word of its own ("Smart Pen", not "Open Keyboard"). */
private val PEN_NAME = Regex("""\b(pen|stylus)\b""", RegexOption.IGNORE_CASE)

/**
 * Which of a pen's two side buttons [keyCode] is (true: the second), from a device that has
 * [sources], is of [keyboardType] and is called [name]; null if it is no pen's.
 */
internal fun penKeyButton(keyCode: Int, sources: Int, keyboardType: Int, name: String): Boolean? {
    val second = when (keyCode) {
        KeyEvent.KEYCODE_STYLUS_BUTTON_PRIMARY -> false
        KeyEvent.KEYCODE_STYLUS_BUTTON_SECONDARY -> true
        KeyEvent.KEYCODE_STYLUS_BUTTON_TERTIARY -> true
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> false 
        else -> return null
    }
    val stylus = sources and InputDevice.SOURCE_STYLUS == InputDevice.SOURCE_STYLUS
    val pen = stylus || keyboardType != InputDevice.KEYBOARD_TYPE_ALPHABETIC || PEN_NAME.containsMatchIn(name)
    return second.takeIf { pen }
}

/** 
 * Mendeteksi klik tombol pena dari MotionEvent (seperti klik kanan/tengah) yang sering dipakai stylus. 
 * true = Tombol sekunder, false = Tombol primer, null = Bukan klik pena.
 */
internal fun penMotionButton(event: MotionEvent): Boolean? {
    if (event.isFromSource(InputDevice.SOURCE_STYLUS) && event.actionMasked == MotionEvent.ACTION_BUTTON_PRESS) {
        if (event.buttonState and MotionEvent.BUTTON_SECONDARY != 0) return true
        if (event.buttonState and MotionEvent.BUTTON_TERTIARY != 0) return true
        if (event.buttonState and MotionEvent.BUTTON_PRIMARY != 0) return false
        if (event.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY != 0) return false
        if (event.buttonState and MotionEvent.BUTTON_STYLUS_SECONDARY != 0) return true
    }
    return null
}