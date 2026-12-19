package tv.quiet.home

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

/**
 * Puts the TV in standby for the sleep timer, and catches the programmed
 * remote button so Sleep can open over the app that is playing. Lock screen,
 * on Android 9 and later, is the sleep action an ordinary app is allowed to
 * take. The service asks for no window content.
 */
class SleepService : AccessibilityService() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var overlay: SleepOverlay
    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            if (intent?.action != Intent.ACTION_SCREEN_OFF) return
            overlay.hide()
            SleepTimer.cancel(context.applicationContext, DockStore(context.applicationContext))
        }
    }

    override fun onServiceConnected() {
        instance = this
        overlay = SleepOverlay(this)
        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(screenOff, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(screenOff, filter)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val listener = keyListener
        if (listener != null) {
            if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount != 0) return true
            if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                stopListening()
                main.post { listener(null) }
                return true
            }
            if (sleepKeyReserved(event.keyCode)) {
                main.post { reservedListener?.invoke(event.keyCode) }
                return true
            }
            if (sleepKeyAssignable(event.keyCode)) {
                stopListening()
                main.post { listener(event.keyCode) }
                return true
            }
            return true
        }
        if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount != 0) {
            return overlayShowing() && swallowWhileOverlay(event.keyCode)
        }
        if (overlayShowing()) {
            if (event.keyCode == KeyEvent.KEYCODE_BACK ||
                sleepKeyMatches(DockStore(this).sleepKeyCode(), event.keyCode)
            ) {
                overlay.hide()
                return true
            }
            return false
        }
        if (sleepKeyMatches(DockStore(this).sleepKeyCode(), event.keyCode)) {
            overlay.show()
            return true
        }
        return false
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        stopListening()
        if (::overlay.isInitialized) overlay.hide()
        runCatching { unregisterReceiver(screenOff) }
        super.onDestroy()
    }

    private fun overlayShowing(): Boolean = ::overlay.isInitialized && overlay.showing

    private fun swallowWhileOverlay(keyCode: Int): Boolean {
        return keyCode == KeyEvent.KEYCODE_BACK ||
            sleepKeyMatches(DockStore(this).sleepKeyCode(), keyCode)
    }

    companion object {
        @Volatile
        private var instance: SleepService? = null

        @Volatile
        private var keyListener: ((Int?) -> Unit)? = null

        @Volatile
        private var reservedListener: ((Int) -> Unit)? = null

        fun sleepNow(): Boolean {
            if (Build.VERSION.SDK_INT < 28) return false
            val service = instance ?: return false
            return service.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        }

        fun listenForKey(onReserved: (Int) -> Unit, onKey: (Int?) -> Unit): Boolean {
            if (instance == null) return false
            reservedListener = onReserved
            keyListener = onKey
            return true
        }

        fun stopListening() {
            keyListener = null
            reservedListener = null
        }

        fun listening(): Boolean = keyListener != null
    }
}

internal fun sleepServiceEnabled(context: Context): Boolean {
    val enabled = Settings.Secure.getString(
        context.contentResolver,
        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
    ).orEmpty()
    if (enabled.isBlank() || enabled == "null") return false
    val expected = ComponentName(context, SleepService::class.java)
    val flat = expected.flattenToString()
    val short = expected.flattenToShortString()
    return enabled.split(':').any { entry ->
        val value = entry.trim()
        value.equals(flat, ignoreCase = true) || value.equals(short, ignoreCase = true)
    }
}
