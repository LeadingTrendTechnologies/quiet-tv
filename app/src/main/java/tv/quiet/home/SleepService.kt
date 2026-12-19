package tv.quiet.home

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent

/**
 * Puts the TV in standby for the sleep timer. Lock screen, on Android 9 and
 * later, is the sleep action an ordinary app is allowed to take. The service
 * asks for no window content and no key events.
 */
class SleepService : AccessibilityService() {
    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            if (intent?.action != Intent.ACTION_SCREEN_OFF) return
            SleepTimer.cancel(context.applicationContext, DockStore(context.applicationContext))
        }
    }

    override fun onServiceConnected() {
        instance = this
        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(screenOff, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(screenOff, filter)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (instance === this) instance = null
        runCatching { unregisterReceiver(screenOff) }
        super.onDestroy()
    }

    companion object {
        @Volatile
        private var instance: SleepService? = null

        fun sleepNow(): Boolean {
            if (Build.VERSION.SDK_INT < 28) return false
            val service = instance ?: return false
            return service.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        }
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
