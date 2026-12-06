package com.enigmacast.ui.player

import android.content.Context
import android.media.AudioManager
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.enigmacast.data.tvhome.TvHomeDevice
import com.enigmacast.domain.player.TouchVolume
import com.enigmacast.domain.player.VolumeNudge
import com.enigmacast.ui.settings.SettingsViewModel

/**
 * On a phone, with the setting on, a vertical swipe on the right of the picture
 * changes the media volume. A television gets this modifier unchanged, so the remote
 * is not involved.
 */
@Composable
fun Modifier.phoneVolumeSwipe(): Modifier {
    val context = LocalContext.current
    val enabled = hiltViewModel<SettingsViewModel>().settings.collectAsStateWithLifecycle().value.touchVolumeEnabled
    val active = enabled && !TvHomeDevice.isTv(context)
    if (!active) return this
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val width = size.width.coerceAtLeast(1)
            val startX = down.position.x / width
            var totalX = 0f
            var totalY = 0f
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
                totalX += change.position.x - change.previousPosition.x
                totalY += change.position.y - change.previousPosition.y
                val nudge = TouchVolume.decide(
                    television = false,
                    enabled = true,
                    startXFraction = startX,
                    deltaXPx = totalX,
                    deltaYPx = totalY,
                )
                if (nudge != VolumeNudge.NONE) {
                    change.consume()
                    adjustMediaVolume(context, nudge)
                    break
                }
            }
        }
    }
}

private fun adjustMediaVolume(context: Context, nudge: VolumeNudge) {
    val direction = when (nudge) {
        VolumeNudge.UP -> AudioManager.ADJUST_RAISE
        VolumeNudge.DOWN -> AudioManager.ADJUST_LOWER
        VolumeNudge.NONE -> return
    }
    val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
}
