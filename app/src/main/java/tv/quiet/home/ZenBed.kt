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
    val players = remember {
        List(2) { slot -> quietPlayer(context, focus = slot == 0) }
    }
    DisposableEffect(players) {
        onDispose { players.forEach { it.release() } }
    }
    val songs = remember { ambientSongs(context.assets.list("ambient")) }
    val opening = remember(songs) {
        if (songs.isEmpty()) -1 else randomOtherIndex(-1, songs.size, Random.nextInt())
    }
    val bed = remember(opening, songs) { ZenBedState(opening, songs) }
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(opening) {
        if (opening < 0) return@LaunchedEffect
        players[0].startSong(songs[opening], play = false)
        ready = true
    }
    val master = remember { Animatable(0f) }
    LaunchedEffect(playing, ready) {
        if (!ready) return@LaunchedEffect
        if (!playing) {
            val audible = master.value > 0f || players.any { it.isPlaying }
            if (audible) {
                coroutineScope {
                    launch {
                        master.animateTo(0f, tween(FADE_OUT_MS, easing = LinearEasing)) {
                            bed.apply(players, value)
                        }
                    }
                    repeat((FADE_OUT_MS / 80).toInt()) {
                        bed.tick(players)
                        bed.apply(players, master.value)
                        delay(80)
                    }
                }
                players.forEach { it.pause() }
            }
            return@LaunchedEffect
        }
        players.forEach { player ->
            if (player.mediaItemCount > 0 && player.playbackState != Player.STATE_ENDED) {
                player.play()
            }
        }
        coroutineScope {
            launch {
                master.animateTo(1f, tween(FADE_IN_MS, easing = LinearEasing)) {
                    bed.apply(players, value)
                }
            }
            while (true) {
                bed.tick(players)
                bed.apply(players, master.value)
                delay(80)
            }
        }
    }
}

private class ZenBedState(opening: Int, private val songs: List<String>) {
    private val songOf = intArrayOf(opening, -1)
    private var active = 0
    private var crossfading = false

    fun tick(players: List<Player>) {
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
        incoming.holdFocus(false)
        incoming.startSong(songs[nextSong], play = true)
        songOf[nextSlot] = nextSong
        crossfading = true
    }

    private fun restartIncoming(players: List<Player>) {
        val nextSlot = 1 - active
        val failed = songOf[nextSlot]
        val nextSong = randomOtherIndex(failed, songs.size, Random.nextInt())
        val incoming = players[nextSlot]
        incoming.holdFocus(false)
        incoming.startSong(songs[nextSong], play = true)
        songOf[nextSlot] = nextSong
    }

    private fun finish(players: List<Player>) {
        val outgoing = players[active]
        val incoming = players[1 - active]
        outgoing.holdFocus(false)
        incoming.holdFocus(true)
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

private fun quietPlayer(context: Context, focus: Boolean): ExoPlayer {
    return ExoPlayer.Builder(context).build().apply {
        repeatMode = Player.REPEAT_MODE_OFF
        volume = 0f
        holdFocus(focus)
        addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                Log.w(TAG, "zen: ${error.message}")
            }
        })
    }
}

private fun Player.holdFocus(handle: Boolean) {
    setAudioAttributes(
        AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build(),
        handle,
    )
}

private fun Player.startSong(name: String, play: Boolean) {
    repeatMode = Player.REPEAT_MODE_OFF
    setMediaItem(MediaItem.fromUri("asset:///ambient/$name"))
    prepare()
    playWhenReady = play
}
