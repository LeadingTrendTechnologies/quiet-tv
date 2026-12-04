package tv.quiet.home

import android.content.Context
import android.util.Log
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val TAG = "QuietZen"
private const val FADE_IN_MS = 8_000
private const val FADE_OUT_MS = 1_000
private const val REST_VOLUME = 0.65f
private const val CONNECT_TIMEOUT_MS = 20_000L
private const val RETRY_PAUSE_MS = 15_000L

/**
 * Ella Radio's mellow smooth-jazz channel: soft sax and guitar, quiet enough
 * for a restaurant. Vocals and uptempo jazz are other channels, not this one.
 */
internal val JAZZ_MOUNTS: List<String> = listOf(
    "https://stream.ella-radio.de/ella-mellow-smooth-jazz/mp3-192/",
)

/**
 * Next mellow-jazz mount. Null starts at the first URL. A failed URL walks
 * the list, and the last mount wraps back to the first.
 */
internal fun nextJazzMount(failed: String?): String {
    val first = JAZZ_MOUNTS.first()
    if (failed == null) return first
    val index = JAZZ_MOUNTS.indexOf(failed)
    if (index < 0 || index == JAZZ_MOUNTS.lastIndex) return first
    return JAZZ_MOUNTS[index + 1]
}

@Composable
fun ZenBed(playing: Boolean) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val gate = remember { PlayGate() }
    val player = remember { quietPlayer(context) }
    var foreground by remember { mutableStateOf(true) }
    DisposableEffect(player, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    gate.open = true
                    foreground = true
                }
                // Stop here, before the fade. The fade used to wait on the next
                // drawn frame, and an app covering home stops those frames, so
                // the music never reached pause(). Clearing the item closes the stream.
                Lifecycle.Event.ON_STOP -> {
                    gate.open = false
                    foreground = false
                    player.volume = 0f
                    player.stop()
                    player.clearMediaItems()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            gate.open = false
            foreground = false
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            player.release()
        }
    }
    val master = remember { Animatable(0f) }
    LaunchedEffect(playing, foreground) {
        if (!playing || !foreground) {
            if (foreground && master.value > 0f) {
                val steps = (FADE_OUT_MS / 80).toInt().coerceAtLeast(1)
                val start = master.value
                for (step in 0 until steps) {
                    if (!gate.open) break
                    val gain = start * (1f - (step + 1f) / steps)
                    master.snapTo(gain)
                    player.volume = gain * REST_VOLUME
                    delay(80)
                }
            }
            master.snapTo(0f)
            player.volume = 0f
            player.stop()
            player.clearMediaItems()
            return@LaunchedEffect
        }
        coroutineScope {
            val fadeIn = launch {
                master.animateTo(1f, tween(FADE_IN_MS, easing = LinearEasing)) {
                    if (gate.open) player.volume = value * REST_VOLUME
                }
            }
            try {
                var failed: String? = null
                while (gate.open) {
                    if (failed == JAZZ_MOUNTS.last()) {
                        player.stop()
                        player.clearMediaItems()
                        delay(RETRY_PAUSE_MS)
                        if (!gate.open) break
                        failed = null
                    }
                    val mount = nextJazzMount(failed)
                    player.tune(mount)
                    awaitMount(player, gate) { master.value }
                    if (!gate.open) break
                    Log.w(TAG, "zen: $mount failed")
                    failed = mount
                }
            } finally {
                fadeIn.cancel()
            }
        }
        if (!gate.open) {
            player.volume = 0f
            player.stop()
            player.clearMediaItems()
        }
    }
}

private class PlayGate {
    @Volatile var open: Boolean = true
}

private suspend fun awaitMount(player: Player, gate: PlayGate, gain: () -> Float) {
    val stale = player.playerError
    var ready = false
    var waited = 0L
    while (gate.open) {
        player.volume = gain() * REST_VOLUME
        val error = player.playerError
        if (error != null && error !== stale) return
        val state = player.playbackState
        if (state == Player.STATE_READY) ready = true
        if (state == Player.STATE_ENDED) return
        if (ready && state == Player.STATE_IDLE) return
        if (!ready) {
            waited += 80
            if (waited >= CONNECT_TIMEOUT_MS) return
        }
        delay(80)
    }
}

private fun quietPlayer(context: Context): ExoPlayer {
    return ExoPlayer.Builder(context).build().apply {
        repeatMode = Player.REPEAT_MODE_OFF
        volume = 0f
        setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(),
            // Leave volume with the television. Taking audio focus makes the
            // remote adjust this app instead of the speakers.
            false,
        )
        addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                Log.w(TAG, "zen: ${error.message}")
            }
        })
    }
}

private fun Player.tune(url: String) {
    stop()
    clearMediaItems()
    setMediaItem(MediaItem.fromUri(url))
    prepare()
    playWhenReady = true
}
