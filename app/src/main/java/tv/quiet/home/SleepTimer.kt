package tv.quiet.home

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

/** Saved when the sleep timer is turned off. */
const val SLEEP_OFF = -1L

val SLEEP_CHOICES_MS: List<Long> = listOf(
    15 * 60_000L,
    30 * 60_000L,
    60 * 60_000L,
    90 * 60_000L,
    120 * 60_000L,
    SLEEP_OFF,
)

/** Null when the sleep timer is off. Anything outside [SLEEP_CHOICES_MS] is treated as off. */
fun sleepDurationMillis(saved: Long): Long? {
    if (saved == SLEEP_OFF) return null
    return if (saved in SLEEP_CHOICES_MS) saved else null
}

/** Remaining time, or null when the timer is off or already due. */
fun sleepRemainingMillis(endsAt: Long, now: Long): Long? {
    if (endsAt <= 0L) return null
    val left = endsAt - now
    return if (left > 0L) left else null
}

/** Whole minutes still showing on the clock. A leftover second still counts as one minute. */
fun sleepRemainingMinutes(remainingMs: Long): Int {
    if (remainingMs <= 0L) return 0
    return ((remainingMs + 59_999L) / 60_000L).toInt().coerceAtLeast(1)
}

internal const val SLEEP_ALARM_ACTION = "tv.quiet.home.SLEEP_TIMER"
private const val SLEEP_ALARM_REQUEST = 71
private const val SLEEP_RETRY_MS = 3_000L

internal object SleepTimer {
    fun start(context: Context, store: DockStore, durationMs: Long) {
        val duration = sleepDurationMillis(durationMs) ?: run {
            cancel(context, store)
            return
        }
        val endsAt = System.currentTimeMillis() + duration
        store.setSleepEndsAt(endsAt)
        schedule(context, endsAt)
    }

    fun cancel(context: Context, store: DockStore) {
        store.setSleepEndsAt(0L)
        cancelAlarm(context)
    }

    fun restore(context: Context, store: DockStore = DockStore(context)) {
        val endsAt = store.sleepEndsAt()
        val now = System.currentTimeMillis()
        when {
            endsAt <= 0L -> cancelAlarm(context)
            endsAt <= now -> {
                store.setSleepEndsAt(0L)
                cancelAlarm(context)
            }
            else -> schedule(context, endsAt)
        }
    }

    fun onAlarm(context: Context, store: DockStore = DockStore(context)) {
        val endsAt = store.sleepEndsAt()
        val now = System.currentTimeMillis()
        if (endsAt <= 0L) {
            cancelAlarm(context)
            return
        }
        if (endsAt > now + 1_000L) {
            schedule(context, endsAt)
            return
        }
        if (SleepService.sleepNow()) {
            store.setSleepEndsAt(0L)
            cancelAlarm(context)
            return
        }
        schedule(context, now + SLEEP_RETRY_MS)
    }

    private fun schedule(context: Context, endsAt: Long) {
        val alarm = context.getSystemService(AlarmManager::class.java) ?: return
        val pending = pending(context)
        val exact = Build.VERSION.SDK_INT < 31 || alarm.canScheduleExactAlarms()
        if (exact) {
            alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endsAt, pending)
        } else {
            alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endsAt, pending)
        }
    }

    private fun cancelAlarm(context: Context) {
        val alarm = context.getSystemService(AlarmManager::class.java) ?: return
        alarm.cancel(pending(context))
    }

    private fun pending(context: Context): PendingIntent {
        val intent = Intent(context, SleepReceiver::class.java).setAction(SLEEP_ALARM_ACTION)
        return PendingIntent.getBroadcast(
            context,
            SLEEP_ALARM_REQUEST,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}

class SleepReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != SLEEP_ALARM_ACTION) return
        SleepTimer.onAlarm(context.applicationContext)
    }
}

class SleepBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        SleepTimer.restore(context.applicationContext)
    }
}
