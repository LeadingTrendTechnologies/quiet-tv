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
import kotlin.random.Random
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val TAG = "QuietZen"
private const val FADE_IN_MS = 8_000
private const val FADE_OUT_MS = 1_000
private const val CROSSFADE_MS = 8_000L
private const val REST_VOLUME = 0.65f

@Composable
fun ZenBed(playing: Boolean) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val gate = remember { PlayGate() }
    val players = remember {
        List(2) { quietPlayer(context) }
    }
    var foreground by remember { mutableStateOf(true) }
    DisposableEffect(players, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    gate.open = true
                    foreground = true
                }
                // Pause here, before the fade. The fade used to wait on the next
                // drawn frame, and an app covering home stops those frames, so
                // the music never reached pause().
                Lifecycle.Event.ON_STOP -> {
                    gate.open = false
                    foreground = false
                    players.forEach { player ->
                        player.volume = 0f
                        player.pause()
                    }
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
            players.forEach { it.release() }
        }
    }
    val songs = remember { ambientSongs(context.assets.list("ambient")) }
    val opening = remember(songs) {
        if (songs.isEmpty()) -1 else randomOtherIndex(-1, songs.size, Random.nextInt())
    }
    val bed = remember(opening, songs) { ZenBedState(opening, songs) { gate.open } }
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(opening) {
        if (opening < 0) return@LaunchedEffect
        players[0].startSong(songs[opening], play = false)
        ready = true
    }
    val master = remember { Animatable(0f) }
    LaunchedEffect(playing, ready, foreground) {
        if (!ready) return@LaunchedEffect
        if (!playing || !foreground) {
            if (foreground && (master.value > 0f || players.any { it.isPlaying })) {
                val steps = (FADE_OUT_MS / 80).toInt().coerceAtLeast(1)
                val start = master.value
                repeat(steps) { step ->
                    if (!gate.open) return@repeat
                    val gain = start * (1f - (step + 1f) / steps)
                    master.snapTo(gain)
                    bed.apply(players, master.value)
                    delay(80)
                }
            }
            master.snapTo(0f)
            bed.apply(players, 0f)
            players.forEach { it.pause() }
            return@LaunchedEffect
        }
        players.forEach { player ->
            if (gate.open &&
                player.mediaItemCount > 0 &&
                player.playbackState != Player.STATE_ENDED
            ) {
                player.play()
            }
        }
        coroutineScope {
            val fadeIn = launch {
                master.animateTo(1f, tween(FADE_IN_MS, easing = LinearEasing)) {
                    if (gate.open) bed.apply(players, value)
                }
            }
            try {
                while (gate.open) {
                    bed.tick(players)
                    if (!gate.open) break
                    bed.apply(players, master.value)
                    delay(80)
                }
            } finally {
                fadeIn.cancel()
            }
        }
        if (!gate.open) {
            players.forEach { player ->
                player.volume = 0f
                player.pause()
            }
        }
    }
}

private class PlayGate {
    @Volatile var open: Boolean = true
}

private class ZenBedState(
    opening: Int,
    private val songs: List<String>,
    private val canPlay: () -> Boolean,
) {
    private val songOf = intArrayOf(opening, -1)
    private var active = 0
    private var crossfading = false

    fun tick(players: List<Player>) {
        if (!canPlay()) return
        val current = players[active]
        if (crossfading) {
            val incoming = players[1 - active]
            if (incoming.playerError != null) {
                restartIncoming(players)
                return
            }
            val remaining = remainingMs(current)
            if (current.playbackState == Player.STATE_ENDED || remaining <= 200L) {
                finish(players)
            }
            return
        }
        if (current.playerError != null || current.playbackState == Player.STATE_ENDED) {
            begin(players)
            finish(players)
            return
        }
        val duration = current.duration
        if (duration <= 0 || duration == C.TIME_UNSET) return
        val position = current.currentPosition
        if (position > CROSSFADE_MS && duration - position <= CROSSFADE_MS) {
            begin(players)
        }
    }

    fun apply(players: List<Player>, master: Float) {
        val ramp = FloatArray(2)
        if (!crossfading) {
            ramp[active] = 1f
        } else {
            val outGain = (remainingMs(players[active]).toFloat() / CROSSFADE_MS).coerceIn(0f, 1f)
            ramp[active] = outGain
            ramp[1 - active] = 1f - outGain
        }
        players.forEachIndexed { index, player ->
            player.volume = master * ramp[index] * REST_VOLUME
        }
    }

    private fun begin(players: List<Player>) {
        val nextSlot = 1 - active
        val nextSong = randomOtherIndex(songOf[active], songs.size, Random.nextInt())
        val incoming = players[nextSlot]
        incoming.startSong(songs[nextSong], play = true)
        songOf[nextSlot] = nextSong
        crossfading = true
    }

    private fun restartIncoming(players: List<Player>) {
        val nextSlot = 1 - active
        val failed = songOf[nextSlot]
        val nextSong = randomOtherIndex(failed, songs.size, Random.nextInt())
        val incoming = players[nextSlot]
        incoming.startSong(songs[nextSong], play = true)
        songOf[nextSlot] = nextSong
    }

    private fun finish(players: List<Player>) {
        val outgoing = players[active]
        outgoing.stop()
        outgoing.clearMediaItems()
        songOf[active] = -1
        active = 1 - active
        crossfading = false
    }

    private fun remainingMs(player: Player): Long {
        val duration = player.duration
        if (duration <= 0 || duration == C.TIME_UNSET) return CROSSFADE_MS
        return (duration - player.currentPosition).coerceAtLeast(0L)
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

private fun Player.startSong(name: String, play: Boolean) {
    repeatMode = Player.REPEAT_MODE_OFF
    setMediaItem(MediaItem.fromUri("asset:///ambient/$name"))
    prepare()
    playWhenReady = play
}
