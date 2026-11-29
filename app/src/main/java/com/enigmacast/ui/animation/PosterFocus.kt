package com.enigmacast.ui.animation

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.enigmacast.ui.theme.EnigmaColors

/**
 * Shared focus treatment for movie and series poster cards: a short scale-up,
 * drawn above its neighbours so the growth is not clipped. Rows and grids
 * should use [ContentPadding] so a focused card is not cut off at the edges.
 */
object PosterFocus {
    /** Inset around a row or grid so a focused card can grow without clipping. */
    val ContentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp)
}

/** Scales a focused poster slightly, with a short animation, and raises it above neighbours. */
@Composable
fun Modifier.posterFocus(focused: Boolean): Modifier {
    val spec = LocalMotionSpec.current
    val scale by animateFloatAsState(
        targetValue = if (focused && spec.animate) spec.cardScale else 1f,
        animationSpec = if (spec.animate) {
            tween(durationMillis = spec.cardMs, easing = FastOutSlowInEasing)
        } else {
            snap()
        },
        label = "posterFocus",
    )
    return this
        .zIndex(if (focused) 1f else 0f)
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
            clip = false
        }
}

/** Soft accent glow under a focused poster, off when motion shadows are disabled. */
@Composable
fun Modifier.posterFocusGlow(focused: Boolean, shape: Shape): Modifier {
    val spec = LocalMotionSpec.current
    return if (focused && spec.shadows) {
        this.shadow(
            16.dp,
            shape,
            clip = false,
            ambientColor = EnigmaColors.Accent.copy(alpha = 0.35f),
            spotColor = EnigmaColors.Cyan.copy(alpha = 0.28f),
        )
    } else {
        this
    }
}
