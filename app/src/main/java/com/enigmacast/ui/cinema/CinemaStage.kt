package com.enigmacast.ui.cinema

import android.view.TextureView
import androidx.annotation.OptIn
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.RawResourceDataSource
import androidx.media3.exoplayer.ExoPlayer
import com.enigmacast.R
import com.enigmacast.domain.cinema.CinemaTheme
import com.enigmacast.playback.PlaybackOwner
import com.enigmacast.ui.theme.EnigmaColors

/** Stops the intro before the film player is created, so only one decoder and one sound are in use. */
object CinemaIntroBridge {
    var stop: (() -> Unit)? = null
    fun requestStop() {
        stop?.invoke()
    }
}

/**
 * Full-screen intro. [onFinished] continues to the film (or returns to settings when previewing).
 * [onCancel] drops the intro and any preparation this session started. A missing or broken
 * intro file calls [onFinished] so playback is not blocked.
 */
@OptIn(UnstableApi::class)
@Suppress("UNUSED_PARAMETER")
@Composable
fun CinemaStage(
    title: String?,
    year: String?,
    theme: CinemaTheme,
    showTitle: Boolean,
    showStatus: Boolean,
    status: String?,
    allowSkip: Boolean,
    sound: Boolean,
    volumePercent: Int,
    curtains: Boolean,
    fade: Boolean,
    playIntro: Boolean,
    owner: PlaybackOwner,
    onFinished: () -> Unit,
    onCancel: () -> Unit,
) {
    val context = LocalContext.current
    var finished by remember { mutableStateOf(false) }
    var introPlayer by remember { mutableStateOf<ExoPlayer?>(null) }
    fun finish() {
        if (finished) return
        finished = true
        CinemaIntroBridge.requestStop()
        onFinished()
    }
    DisposableEffect(playIntro) {
        if (!playIntro) return@DisposableEffect onDispose { }
        var player: ExoPlayer? = null
        fun release() {
            player?.release()
            player = null
            if (owner.current == PlaybackOwner.Owner.CINEMA) owner.release(PlaybackOwner.Owner.CINEMA)
        }
        CinemaIntroBridge.stop = { release() }
        owner.register(PlaybackOwner.Owner.CINEMA) { release() }
        owner.claim(PlaybackOwner.Owner.CINEMA)
        val created = runCatching {
            ExoPlayer.Builder(context).build().also { exo ->
                exo.volume = if (sound) volumePercent.coerceIn(0, 100) / 100f else 0f
                exo.setMediaItem(MediaItem.fromUri(RawResourceDataSource.buildRawResourceUri(R.raw.cinema_intro)))
                exo.addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(state: Int) {
                        if (state == Player.STATE_ENDED) finish()
                    }
                    override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                        finish()
                    }
                })
                exo.prepare()
                exo.playWhenReady = true
            }
        }.getOrNull()
        if (created == null) finish() else {
            player = created
            introPlayer = created
        }
        onDispose {
            CinemaIntroBridge.stop = null
            introPlayer = null
            release()
            owner.unregister(PlaybackOwner.Owner.CINEMA)
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusable(),
    ) {
        BackHandler { onCancel() }
        // The theme art is only a stand-in until the first video frame. On screen that is a
        // flash of about a second, so the intro stays black until the mp4 itself is visible.
        if (playIntro && introPlayer != null) {
            AndroidView(
                factory = { TextureView(it) },
                update = { view -> introPlayer?.setVideoTextureView(view) },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** Dimmed theme while the film is paused. The picture itself is not covered when this is hidden. */
@Composable
fun CinemaIntermission(theme: CinemaTheme, title: String?) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
        if (theme != CinemaTheme.OLED) {
            Image(
                painterResource(themeDrawable(theme)),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().alpha(0.35f),
            )
        }
        if (!title.isNullOrBlank()) {
            Text(title, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

fun themeDrawable(theme: CinemaTheme): Int = when (theme) {
    CinemaTheme.CLASSIC -> R.drawable.cinema_theme_classic
    CinemaTheme.MODERN -> R.drawable.cinema_theme_modern
    CinemaTheme.GOLD -> R.drawable.cinema_theme_gold
    CinemaTheme.OLED -> R.drawable.cinema_theme_oled
}

/** Focus ring colour used by the settings cards. */
val CinemaCardBorder: Color get() = EnigmaColors.Focus
