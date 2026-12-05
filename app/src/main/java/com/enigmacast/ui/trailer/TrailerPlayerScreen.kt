package com.enigmacast.ui.trailer

import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.tv.material3.Text
import com.enigmacast.R
import com.enigmacast.domain.trailer.TrailerClip
import com.enigmacast.domain.trailer.TrailerSelector
import com.enigmacast.playback.PlaybackOwner
import com.enigmacast.ui.components.EnigmaGlassButton
import com.enigmacast.ui.theme.EnigmaColors
import com.enigmacast.ui.theme.NavigationSoundsForWindow
import com.enigmacast.ui.theme.requestWhenReady
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.PlayerConstants
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.YouTubePlayer
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.listeners.AbstractYouTubePlayerListener
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.options.IFramePlayerOptions
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.views.YouTubePlayerView
import kotlinx.coroutines.delay

private enum class TrailerPhase { Loading, Playing, Trying, Failed }

private const val READY_TIMEOUT_MS = 12_000L
private const val SEEK_SECONDS = 10f

/**
 * Official YouTube trailer inside the app. The iframe keeps YouTube's own controls, logo and ads.
 * The remote drives play, pause and seek through the player API; Back closes and does not open YouTube.
 */
@Composable
fun TrailerPlayerScreen(
    clips: List<TrailerClip>,
    startIndex: Int,
    autoPlay: Boolean,
    fullscreen: Boolean,
    owner: PlaybackOwner,
    onClose: () -> Unit,
) {
    var index by remember(clips, startIndex) { mutableIntStateOf(startIndex.coerceIn(0, (clips.size - 1).coerceAtLeast(0))) }
    var attempts by remember(clips, startIndex) { mutableIntStateOf(1) }
    var phase by remember(clips, startIndex) { mutableStateOf(TrailerPhase.Loading) }
    var position by remember { mutableFloatStateOf(0f) }
    var playing by remember(autoPlay) { mutableStateOf(autoPlay) }
    var youtube by remember { mutableStateOf<YouTubePlayer?>(null) }
    val playerFocus = remember { FocusRequester() }
    val closeFocus = remember { FocusRequester() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    DisposableEffect(Unit) {
        owner.register(PlaybackOwner.Owner.TRAILER) { onClose() }
        owner.claim(PlaybackOwner.Owner.TRAILER)
        onDispose {
            owner.release(PlaybackOwner.Owner.TRAILER)
            owner.unregister(PlaybackOwner.Owner.TRAILER)
        }
    }

    fun load(player: YouTubePlayer, at: Int) {
        val id = clips.getOrNull(at)?.videoId ?: return
        phase = TrailerPhase.Loading
        position = 0f
        if (autoPlay) player.loadVideo(id, 0f) else player.cueVideo(id, 0f)
    }

    fun failOrNext() {
        val next = TrailerSelector.nextIndex(index, clips.size, attempts)
        if (next == null) {
            phase = TrailerPhase.Failed
            return
        }
        attempts += 1
        index = next
        phase = TrailerPhase.Trying
        youtube?.let { load(it, next) } ?: run { phase = TrailerPhase.Failed }
    }

    LaunchedEffect(index, phase) {
        if (phase != TrailerPhase.Loading && phase != TrailerPhase.Trying) return@LaunchedEffect
        delay(READY_TIMEOUT_MS)
        if (phase == TrailerPhase.Loading || phase == TrailerPhase.Trying) failOrNext()
    }
    LaunchedEffect(Unit) { playerFocus.requestWhenReady() }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        NavigationSoundsForWindow()
        Column(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .padding(if (fullscreen) 24.dp else 72.dp)
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.MediaPlayPause -> { toggle(youtube, playing) { playing = it }; true }
                        Key.MediaPlay -> { youtube?.play(); playing = true; true }
                        Key.MediaPause -> { youtube?.pause(); playing = false; true }
                        else -> false
                    }
                },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            val message = when (phase) {
                TrailerPhase.Loading -> stringResource(R.string.trailer_loading)
                TrailerPhase.Trying -> stringResource(R.string.trailer_trying_other)
                TrailerPhase.Playing -> null
                TrailerPhase.Failed -> stringResource(R.string.trailer_none)
            }
            if (message != null) {
                Text(message, color = EnigmaColors.Text, fontSize = 18.sp, modifier = Modifier.padding(bottom = 12.dp))
            }
            if (phase != TrailerPhase.Failed && clips.isNotEmpty()) {
                Box(
                    Modifier
                        .then(if (fullscreen) Modifier.fillMaxWidth() else Modifier.widthIn(max = 960.dp).fillMaxWidth())
                        .aspectRatio(16f / 9f)
                        .focusRequester(playerFocus)
                        .focusable()
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (event.key) {
                                Key.DirectionLeft -> { youtube?.seekTo((position - SEEK_SECONDS).coerceAtLeast(0f)); true }
                                Key.DirectionRight -> { youtube?.seekTo(position + SEEK_SECONDS); true }
                                Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                                    toggle(youtube, playing) { playing = it }
                                    true
                                }
                                Key.DirectionDown -> {
                                    closeFocus.requestFocus()
                                    true
                                }
                                else -> false
                            }
                        },
                ) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { context ->
                            YouTubePlayerView(context).apply {
                                enableAutomaticInitialization = false
                                isFocusable = false
                                descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                                layoutParams = FrameLayout.LayoutParams(
                                    FrameLayout.LayoutParams.MATCH_PARENT,
                                    FrameLayout.LayoutParams.MATCH_PARENT,
                                )
                                lifecycle.addObserver(this)
                                val options = IFramePlayerOptions.Builder(context)
                                    .controls(1)
                                    .rel(0)
                                    .ivLoadPolicy(3)
                                    .build()
                                initialize(
                                    object : AbstractYouTubePlayerListener() {
                                        override fun onReady(youTubePlayer: YouTubePlayer) {
                                            youtube = youTubePlayer
                                            load(youTubePlayer, index)
                                        }

                                        override fun onCurrentSecond(youTubePlayer: YouTubePlayer, second: Float) {
                                            position = second
                                        }

                                        override fun onStateChange(youTubePlayer: YouTubePlayer, state: PlayerConstants.PlayerState) {
                                            when (state) {
                                                PlayerConstants.PlayerState.PLAYING, PlayerConstants.PlayerState.PAUSED,
                                                PlayerConstants.PlayerState.VIDEO_CUED,
                                                -> phase = TrailerPhase.Playing
                                                PlayerConstants.PlayerState.ENDED -> playing = false
                                                else -> Unit
                                            }
                                            playing = state == PlayerConstants.PlayerState.PLAYING
                                        }

                                        override fun onError(youTubePlayer: YouTubePlayer, error: PlayerConstants.PlayerError) {
                                            android.util.Log.i("EnigmaTrailer", "youtube $error")
                                            failOrNext()
                                        }
                                    },
                                    true,
                                    options,
                                )
                            }
                        },
                        onRelease = { view ->
                            lifecycle.removeObserver(view)
                            view.release()
                            youtube = null
                        },
                    )
                }
            }
            Row(
                Modifier.padding(top = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (phase == TrailerPhase.Failed) {
                    EnigmaGlassButton(stringResource(R.string.trailer_retry), {
                        attempts = 1
                        index = startIndex.coerceIn(0, (clips.size - 1).coerceAtLeast(0))
                        phase = TrailerPhase.Loading
                        youtube?.let { load(it, index) }
                    })
                }
                EnigmaGlassButton(
                    stringResource(R.string.trailer_close),
                    onClose,
                    Modifier.focusRequester(closeFocus),
                )
            }
        }
    }
}

private fun toggle(player: YouTubePlayer?, playing: Boolean, setPlaying: (Boolean) -> Unit) {
    if (playing) player?.pause() else player?.play()
    setPlaying(!playing)
}
