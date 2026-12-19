package tv.quiet.home

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

class MainActivity : ComponentActivity() {
    private var homeArrivals by mutableIntStateOf(0)
    private var gear by mutableStateOf(ConnectedGear.Absent)
    private var lastVolumeMs = 0L
    private var gearRead = 0
    private val gearHandler = Handler(Looper.getMainLooper())
    private var idleScreenHold = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        SleepTimer.restore(this)
        setContent {
            QuietHome(homeArrivals, gear, onIdleScreenHold = ::setIdleScreenHold)
        }
    }

    override fun onResume() {
        super.onResume()
        applyIdleScreenHold()
        val read = ++gearRead
        refreshGear(read, 0)
    }

    override fun onPause() {
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        gearRead++
        gearHandler.removeCallbacksAndMessages(null)
        super.onPause()
    }

    internal fun setIdleScreenHold(hold: Boolean) {
        idleScreenHold = hold
        applyIdleScreenHold()
    }

    private fun applyIdleScreenHold() {
        val hold = idleScreenHold &&
            lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        if (hold) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (isHomeIntent(intent) && !updateVisual.value.active) homeArrivals++
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_HOME &&
            event.action == KeyEvent.ACTION_DOWN &&
            event.repeatCount == 0
        ) {
            if (!updateVisual.value.active) homeArrivals++
            return true
        }
        if (gear.sonos && shouldNudgeVolume(event.keyCode, event.action, event.repeatCount, SystemClock.uptimeMillis(), lastVolumeMs)) {
            lastVolumeMs = SystemClock.uptimeMillis()
            nudgeVolume(event.keyCode)
        } else if (event.action == KeyEvent.ACTION_DOWN &&
            (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP || event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)
        ) {
            lastVolumeMs = SystemClock.uptimeMillis()
        }
        return super.dispatchKeyEvent(event)
    }

    private fun nudgeVolume(keyCode: Int) {
        val manager = getSystemService("hdmi_control") ?: return
        val client = manager.javaClass.methods
            .firstOrNull { it.name == "getPlaybackClient" && it.parameterCount == 0 }
            ?.invoke(manager) ?: return
        val send = client.javaClass.methods.firstOrNull { method ->
            method.name == "sendKeyEvent" &&
                method.parameterTypes.contentEquals(
                    arrayOf(Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType),
                )
        } ?: return
        send.invoke(client, keyCode, true)
        send.invoke(client, keyCode, false)
    }

    private fun refreshGear(read: Int, attempt: Int) {
        if (read != gearRead || isDestroyed) return
        val devices = runCatching { hdmiNeighbors(this) }.getOrDefault(emptyList())
        if (devices.isNotEmpty() || attempt >= GEAR_READ_ATTEMPTS - 1) {
            gear = connectedGear(devices)
            return
        }
        gearHandler.postDelayed({ refreshGear(read, attempt + 1) }, GEAR_READ_GAP_MS)
    }
}

internal fun shouldNudgeVolume(
    keyCode: Int,
    action: Int,
    repeatCount: Int,
    nowMs: Long,
    lastMs: Long,
): Boolean {
    if (action != KeyEvent.ACTION_DOWN || repeatCount != 0) return false
    if (keyCode != KeyEvent.KEYCODE_VOLUME_UP && keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) return false
    return nowMs - lastMs >= VOLUME_NUDGE_GAP_MS
}

private const val VOLUME_NUDGE_GAP_MS = 1_000L
private const val GEAR_READ_ATTEMPTS = 3
private const val GEAR_READ_GAP_MS = 2_000L

internal fun isHomeIntent(intent: Intent): Boolean =
    intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_HOME)
