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
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.random.Random
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import tv.quiet.home.R

private const val FADE_MS = 900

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
            ExoPlayer.Builder(context).build().apply {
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
    DisposableEffect(players, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> players.forEach { player ->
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
    val playlist = remember { clips.toList() }
    LaunchedEffect(playlist) {
        if (playlist.isEmpty()) return@LaunchedEffect
        var slot = 0
        var index = startIndex.coerceIn(0, playlist.lastIndex)
        suspend fun show(target: Int, clipIndex: Int) {
            val clip = playlist[clipIndex]
            val playing = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            players[target].startClip(clip, playing)
            players[target].awaitReady(clip)
        }
        show(0, index)
        alphas[0].animateTo(1f, tween(FADE_MS, easing = LinearEasing))
        onClip(index)
        while (true) {
            try {
                players[slot].awaitClipFinished()
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                delay(1_000)
                continue
            }
            players[slot].pause()
            val nextIndex = randomOtherIndex(index, playlist.size, Random.nextInt())
            val nextSlot = 1 - slot
            try {
                show(nextSlot, nextIndex)
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                delay(1_000)
                continue
            }
            onClip(nextIndex)
            coroutineScope {
                launch { alphas[slot].animateTo(0f, tween(FADE_MS, easing = LinearEasing)) }
                alphas[nextSlot].animateTo(1f, tween(FADE_MS, easing = LinearEasing))
            }
            players[slot].stop()
            players[slot].clearMediaItems()
            slot = nextSlot
            index = nextIndex
        }
    }
    Box(modifier.fillMaxSize()) {
        players.forEachIndexed { slot, player ->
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
                    view
                },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = alphas[slot].value }
                    .focusProperties { canFocus = false }
                    .focusable(false),
            )
        }
    }
}

private fun Player.startClip(clipName: String, play: Boolean) {
    repeatMode = Player.REPEAT_MODE_OFF
    setMediaItem(MediaItem.fromUri("asset:///backdrops/$clipName"))
    prepare()
    playWhenReady = play
}

/** Plays one clip straight through. A jump back toward the start counts as finished. */
private suspend fun Player.awaitClipFinished() {
    var furthest = 0L
    while (true) {
        val length = duration
        val position = currentPosition
        if (position + 400 < furthest) return
        if (position > furthest) furthest = position
        if (playbackState == Player.STATE_ENDED) return
        val knownLength = length > 0 && length != C.TIME_UNSET
        if (knownLength && length - position <= 200) return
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
