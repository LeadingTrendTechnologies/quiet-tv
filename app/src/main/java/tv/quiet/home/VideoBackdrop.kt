package tv.quiet.home

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import tv.quiet.home.R

private const val FADE_MS = 900
private const val PRELOAD_MS = 2_500L
private const val END_SLACK_MS = 200L

@Composable
fun VideoBackdrop(
    clips: List<String>,
    startIndex: Int,
    onClip: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val players = remember {
        List(2) {
            ExoPlayer.Builder(context)
                .setLoadControl(backdropLoadControl())
                .setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF)
                .build()
                .apply {
                    repeatMode = Player.REPEAT_MODE_OFF
                    volume = 0f
                    trackSelectionParameters = trackSelectionParameters
                        .buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                        .build()
                    setAudioAttributes(AudioAttributes.DEFAULT, /* handleAudioFocus = */ false)
                }
        }
    }
    val front = remember { mutableIntStateOf(0) }
    DisposableEffect(players, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    val player = players[front.intValue]
                    if (player.mediaItemCount > 0 &&
                        player.playbackState != Player.STATE_IDLE &&
                        player.playbackState != Player.STATE_ENDED
                    ) {
                        player.play()
                    }
                }
                Lifecycle.Event.ON_STOP -> players.forEach { it.pause() }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            players.forEach { it.release() }
        }
    }
    val alphas = listOf(remember { Animatable(0f) }, remember { Animatable(0f) })
    val library = remember { BackdropCache(File(context.filesDir, "backdrops")) }
    LaunchedEffect(clips) {
        val playlist = clips
        if (playlist.isEmpty()) return@LaunchedEffect
        var slot = 0
        var index = startIndex.coerceIn(0, playlist.lastIndex)
        var upcoming = -1
        var prefetch: Job? = null
        suspend fun show(target: Int, clipIndex: Int, play: Boolean) {
            val name = playlist[clipIndex]
            library.ensure(name)
            val playing = play && lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            players[target].startClip(library.file(name), playing)
            players[target].awaitReady(name)
        }
        suspend fun obtain(preferred: Int, except: Int): Int? {
            val order = ArrayList<Int>(playlist.size)
            if (preferred in playlist.indices && preferred != except) order += preferred
            for (candidate in playlist.indices) {
                if (candidate != except && candidate !in order) order += candidate
            }
            if (order.isEmpty() && except in playlist.indices) order += except
            for (candidate in order) {
                try {
                    library.ensure(playlist[candidate])
                    return candidate
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                }
            }
            return null
        }
        suspend fun arm(current: Int) {
            val previous = prefetch
            prefetch = null
            previous?.cancel()
            previous?.join()
            val pick = randomOtherIndex(current, playlist.size, Random.nextInt())
            upcoming = pick
            library.retain(playlist[current], playlist[pick])
            prefetch = launch {
                try {
                    library.ensure(playlist[pick])
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                }
            }
        }
        index = obtain(index, except = -1) ?: return@LaunchedEffect
        show(0, index, play = true)
        front.intValue = 0
        alphas[0].animateTo(1f, tween(FADE_MS, easing = LinearEasing))
        onClip(index)
        arm(index)
        while (true) {
            try {
                players[slot].awaitRemaining(PRELOAD_MS)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                delay(1_000)
                continue
            }
            val nextSlot = 1 - slot
            var preparedIndex = -1
            var guard = 0
            while (preparedIndex < 0 && guard < playlist.size) {
                guard++
                val incoming = upcoming
                try {
                    prefetch?.join()
                    if (incoming !in playlist.indices || !library.has(playlist[incoming])) {
                        val fetched = obtain(incoming, except = index) ?: break
                        upcoming = fetched
                    }
                    val use = upcoming
                    library.retain(playlist[index], playlist[use])
                    coroutineScope {
                        val ready = async { show(nextSlot, use, play = false) }
                        players[slot].awaitRemaining(END_SLACK_MS)
                        ready.await()
                    }
                    preparedIndex = use
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    upcoming = randomOtherIndex(index, playlist.size, Random.nextInt())
                    prefetch = launch {
                        try {
                            library.ensure(playlist[upcoming])
                        } catch (error: Exception) {
                            if (error is CancellationException) throw error
                        }
                    }
                    delay(1_000)
                }
            }
            if (preparedIndex < 0) {
                delay(1_000)
                continue
            }
            onClip(preparedIndex)
            front.intValue = nextSlot
            alphas[nextSlot].snapTo(0f)
            alphas[slot].snapTo(1f)
            withFrameNanos { }
            if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                players[nextSlot].play()
            }
            alphas[nextSlot].animateTo(1f, tween(FADE_MS, easing = LinearEasing))
            alphas[slot].snapTo(0f)
            players[slot].stop()
            players[slot].clearMediaItems()
            slot = nextSlot
            index = preparedIndex
            arm(index)
        }
    }
    Box(modifier.fillMaxSize()) {
        players.forEachIndexed { index, player ->
            val alpha = alphas[index].value
            AndroidView(
                factory = { viewContext ->
                    val view = LayoutInflater.from(viewContext)
                        .inflate(R.layout.backdrop_player, null, false) as PlayerView
                    view.player = player
                    view.useController = false
                    view.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    view.setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                    view.isClickable = false
                    view.isFocusable = false
                    view.isFocusableInTouchMode = false
                    view.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                    view.alpha = alpha
                    view
                },
                update = { view -> view.alpha = alpha },
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(if (index == front.intValue) 1f else 0f)
                    .focusProperties { canFocus = false }
                    .focusable(false),
            )
        }
    }
}

private fun backdropLoadControl(): DefaultLoadControl {
    return DefaultLoadControl.Builder()
        .setBufferDurationsMs(
            /* minBufferMs = */ 15_000,
            /* maxBufferMs = */ 50_000,
            /* bufferForPlaybackMs = */ 1_000,
            /* bufferForPlaybackAfterRebufferMs = */ 2_000,
        )
        .setPrioritizeTimeOverSizeThresholds(true)
        .build()
}

private fun Player.startClip(clip: File, play: Boolean) {
    repeatMode = Player.REPEAT_MODE_OFF
    setMediaItem(MediaItem.fromUri(clip.toURI().toString()))
    prepare()
    playWhenReady = play
}

/**
 * Returns once playback is within [withinMs] of the end.
 * A jump back toward the start counts as finished.
 */
private suspend fun Player.awaitRemaining(withinMs: Long) {
    var furthest = 0L
    while (true) {
        val length = duration
        val position = currentPosition
        if (position + 400 < furthest) return
        if (position > furthest) furthest = position
        if (playbackState == Player.STATE_ENDED) return
        val knownLength = length > 0 && length != C.TIME_UNSET
        if (knownLength && length - position <= withinMs) return
        playerError?.let { throw it }
        delay(80)
    }
}

private suspend fun Player.awaitReady(clipName: String) {
    suspendCancellableCoroutine { continuation ->
        fun currentUri(): String? = currentMediaItem?.localConfiguration?.uri?.toString()
        fun ready(): Boolean {
            val current = currentUri() ?: return false
            return playbackState == Player.STATE_READY && current.endsWith(clipName)
        }
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (ready() && continuation.isActive) {
                    removeListener(this)
                    continuation.resume(Unit)
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (ready() && continuation.isActive) {
                    removeListener(this)
                    continuation.resume(Unit)
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (continuation.isActive) {
                    removeListener(this)
                    continuation.resumeWithException(error)
                }
            }
        }
        addListener(listener)
        if (ready() && continuation.isActive) {
            removeListener(listener)
            continuation.resume(Unit)
        }
        continuation.invokeOnCancellation { removeListener(listener) }
    }
}
