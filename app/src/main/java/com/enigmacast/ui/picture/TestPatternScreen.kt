package com.enigmacast.ui.picture

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import com.enigmacast.domain.picture.PatternSwatch
import com.enigmacast.domain.picture.TestPattern
import com.enigmacast.ui.theme.requestWhenReady

/** Full-screen bars and grey ramp. Drawn here; nothing is loaded from the network. */
@Composable
fun TestPatternScreen(onBack: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestWhenReady() }
    Box(
        Modifier
            .fillMaxSize()
            .focusRequester(focus)
            .onPreviewKeyEvent { event ->
                val back = event.key == Key.Back || event.key == Key.Escape
                if (back && event.type == KeyEventType.KeyUp) onBack()
                back
            }
            .focusable(),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val colorHeight = size.height * TestPattern.COLOR_FRACTION
            paintRow(TestPattern.colorBars, 0f, colorHeight, size.width)
            paintRow(TestPattern.greyRamp(), colorHeight, size.height - colorHeight, size.width)
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.paintRow(
    bars: List<PatternSwatch>,
    top: Float,
    height: Float,
    width: Float,
) {
    if (bars.isEmpty() || height <= 0f || width <= 0f) return
    val barWidth = width / bars.size
    bars.forEachIndexed { index, bar ->
        drawRect(
            color = Color(bar.red, bar.green, bar.blue),
            topLeft = Offset(index * barWidth, top),
            size = Size(barWidth + 1f, height),
        )
    }
}
