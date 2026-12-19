package tv.quiet.home

import android.view.KeyEvent

internal const val SLEEP_KEY_NONE = -1

private val SLEEP_RESERVED_KEYS = setOf(
    KeyEvent.KEYCODE_DPAD_UP,
    KeyEvent.KEYCODE_DPAD_DOWN,
    KeyEvent.KEYCODE_DPAD_LEFT,
    KeyEvent.KEYCODE_DPAD_RIGHT,
    KeyEvent.KEYCODE_DPAD_CENTER,
    KeyEvent.KEYCODE_ENTER,
    KeyEvent.KEYCODE_NUMPAD_ENTER,
    KeyEvent.KEYCODE_BACK,
    KeyEvent.KEYCODE_HOME,
    KeyEvent.KEYCODE_VOLUME_UP,
    KeyEvent.KEYCODE_VOLUME_DOWN,
    KeyEvent.KEYCODE_VOLUME_MUTE,
    KeyEvent.KEYCODE_MUTE,
    KeyEvent.KEYCODE_POWER,
    KeyEvent.KEYCODE_SLEEP,
    KeyEvent.KEYCODE_WAKEUP,
    KeyEvent.KEYCODE_TV_POWER,
    KeyEvent.KEYCODE_STB_POWER,
)

/** D-pad, OK, Back, Home, volume, mute, and power stay with the TV. */
fun sleepKeyReserved(keyCode: Int): Boolean = keyCode in SLEEP_RESERVED_KEYS

fun sleepKeyAssignable(keyCode: Int): Boolean =
    keyCode > 0 && !sleepKeyReserved(keyCode)

fun sleepKeyMatches(assigned: Int?, keyCode: Int): Boolean =
    assigned != null && assigned == keyCode

fun sleepSavedKey(saved: Int): Int? {
    if (saved == SLEEP_KEY_NONE) return null
    return saved.takeIf(::sleepKeyAssignable)
}

fun sleepKeyLabel(keyCode: Int?): String {
    if (keyCode == null) return ""
    val raw = KeyEvent.keyCodeToString(keyCode)
    val stripped = raw.removePrefix("KEYCODE_").replace('_', ' ')
    return if (stripped.isBlank() || stripped == keyCode.toString()) {
        "Button $keyCode"
    } else {
        stripped.lowercase().replaceFirstChar { it.titlecase() }
    }
}
