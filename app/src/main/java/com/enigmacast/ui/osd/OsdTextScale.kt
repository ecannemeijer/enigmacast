package com.enigmacast.ui.osd

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.enigmacast.domain.osd.OsdTextSize
import com.enigmacast.ui.settings.SettingsViewModel

/** The saved OSD text step. Does not touch the type size used on Settings screens. */
@Composable
fun rememberOsdTextStep(): Int {
    val settings = hiltViewModel<SettingsViewModel>().settings.collectAsStateWithLifecycle().value
    return OsdTextSize.sanitize(settings.osdTextStep)
}

/**
 * Enlarges text inside [content]. This Compose version turns `sp` into pixels from
 * [Density.density] and ignores a custom font scale, so the large step raises density.
 * Settings screens are outside this provider, so their type size stays as it is.
 */
@Composable
fun OsdTextScale(step: Int, content: @Composable () -> Unit) {
    val factor = OsdTextSize.factor(step)
    if (factor == 1f) {
        content()
        return
    }
    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(density.density * factor, density.fontScale),
        content = content,
    )
}

/**
 * Same as [OsdTextScale] for children that use [BoxScope] (`Modifier.align`).
 * Called from inside a [Box].
 */
@Composable
fun BoxScope.OsdTextScale(step: Int, content: @Composable BoxScope.() -> Unit) {
    val factor = OsdTextSize.factor(step)
    if (factor == 1f) {
        content()
        return
    }
    val density = LocalDensity.current
    val scope = this
    CompositionLocalProvider(LocalDensity provides Density(density.density * factor, density.fontScale)) {
        scope.content()
    }
}

/** A full-screen box whose text follows [step]. Replaces a plain [Box] on the player OSD. */
@Composable
fun OsdScaledBox(step: Int, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val factor = OsdTextSize.factor(step)
    if (factor == 1f) {
        Box(modifier, content = content)
        return
    }
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density * factor, density.fontScale)) {
        Box(modifier, content = content)
    }
}
