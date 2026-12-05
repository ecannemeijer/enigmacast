package com.enigmacast.ui.cinema

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.enigmacast.R
import com.enigmacast.domain.cinema.CinemaSettings
import com.enigmacast.domain.cinema.CinemaTheme
import com.enigmacast.playback.PlaybackOwner
import com.enigmacast.ui.components.EnigmaGlassButton
import com.enigmacast.ui.theme.EnigmaColors
import com.enigmacast.ui.theme.ToggleRow
import com.enigmacast.ui.theme.TvChoiceDialog

@Composable
fun CinemaSettingsPanel(
    settings: CinemaSettings,
    onChange: ((CinemaSettings) -> CinemaSettings) -> Unit,
    owner: PlaybackOwner,
    contentFocus: FocusRequester,
) {
    var preview by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    val s = settings.sanitized()
    Text(stringResource(R.string.cinema_section_general), color = EnigmaColors.Muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 12.dp))
    ToggleRow(
        stringResource(R.string.cinema_enable),
        s.enabled,
        { _ -> onChange { it.copy(enabled = !s.enabled) } },
        modifier = Modifier.focusRequester(contentFocus),
        description = stringResource(R.string.cinema_enable_desc),
    )
    if (s.enabled) {
        ToggleRow(stringResource(R.string.cinema_iptv_movies), s.iptvMovies, { _ -> onChange { it.copy(iptvMovies = !s.iptvMovies) } })
        ToggleRow(stringResource(R.string.cinema_iptv_series), s.iptvSeries, { _ -> onChange { it.copy(iptvSeries = !s.iptvSeries) } })
        ToggleRow(stringResource(R.string.cinema_torrent_movies), s.torrentMovies, { _ -> onChange { it.copy(torrentMovies = !s.torrentMovies) } })
        ToggleRow(stringResource(R.string.cinema_torrent_series), s.torrentSeries, { _ -> onChange { it.copy(torrentSeries = !s.torrentSeries) } })
        Text(stringResource(R.string.cinema_theme), color = EnigmaColors.Text, fontSize = 16.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CinemaTheme.entries.forEach { theme ->
                ThemeCard(theme, theme == s.theme) { onChange { it.copy(theme = theme) } }
            }
        }
        ToggleRow(stringResource(R.string.cinema_intro), s.introEnabled, { _ -> onChange { it.copy(introEnabled = !s.introEnabled) } })
        if (s.introEnabled) {
            ToggleRow(stringResource(R.string.cinema_intro_sound), s.introSound, { _ -> onChange { it.copy(introSound = !s.introSound) } })
            if (s.introSound) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EnigmaGlassButton("−", { onChange { it.copy(introVolume = (s.introVolume - 10).coerceAtLeast(0)) } }, compact = true)
                    Text(stringResource(R.string.cinema_intro_volume, s.introVolume), color = EnigmaColors.Text, fontSize = 16.sp, modifier = Modifier.padding(top = 10.dp))
                    EnigmaGlassButton("+", { onChange { it.copy(introVolume = (s.introVolume + 10).coerceAtMost(100)) } }, compact = true)
                }
            }
            ToggleRow(stringResource(R.string.cinema_allow_skip), s.allowSkip, { _ -> onChange { it.copy(allowSkip = !s.allowSkip) } })
            ToggleRow(stringResource(R.string.cinema_skip_resume), s.skipIntroWhenResuming, { _ -> onChange { it.copy(skipIntroWhenResuming = !s.skipIntroWhenResuming) } }, description = stringResource(R.string.cinema_skip_resume_desc))
            ToggleRow(stringResource(R.string.cinema_once_series), s.introOncePerSeriesSession, { _ -> onChange { it.copy(introOncePerSeriesSession = !s.introOncePerSeriesSession) } }, description = stringResource(R.string.cinema_once_series_desc))
            EnigmaGlassButton(stringResource(R.string.cinema_preview), { preview = true }, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
        }
        ToggleRow(stringResource(R.string.cinema_show_title), s.showTitle, { _ -> onChange { it.copy(showTitle = !s.showTitle) } })
        ToggleRow(stringResource(R.string.cinema_show_status), s.showStatus, { _ -> onChange { it.copy(showStatus = !s.showStatus) } })
        if (s.theme == CinemaTheme.CLASSIC) {
            ToggleRow(stringResource(R.string.cinema_curtains), s.animatedCurtains, { _ -> onChange { it.copy(animatedCurtains = !s.animatedCurtains) } }, description = stringResource(R.string.cinema_curtains_desc))
        }
        ToggleRow(stringResource(R.string.cinema_fade), s.fadeTransition, { _ -> onChange { it.copy(fadeTransition = !s.fadeTransition) } })
        Text(stringResource(R.string.cinema_section_playback), color = EnigmaColors.Muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 12.dp))
        ToggleRow(stringResource(R.string.cinema_match_rate), s.matchFrameRate, { _ -> onChange { it.copy(matchFrameRate = !s.matchFrameRate) } }, description = stringResource(R.string.cinema_match_rate_desc))
        ToggleRow(stringResource(R.string.cinema_intermission), s.intermissionOnPause, { _ -> onChange { it.copy(intermissionOnPause = !s.intermissionOnPause) } }, description = stringResource(R.string.cinema_intermission_desc))
    }
    EnigmaGlassButton(stringResource(R.string.cinema_reset), { confirmReset = true }, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
    if (confirmReset) {
        TvChoiceDialog(
            title = stringResource(R.string.cinema_reset_title),
            message = stringResource(R.string.cinema_reset_message),
            choices = listOf(stringResource(R.string.cinema_reset_confirm), stringResource(R.string.cancel)),
            onChoose = { index ->
                confirmReset = false
                if (index == 0) onChange { CinemaSettings() }
            },
            onDismiss = { confirmReset = false },
        )
    }
    if (preview) {
        Dialog(onDismissRequest = { preview = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            CinemaStage(
            title = stringResource(R.string.cinema_preview),
            year = null,
            theme = s.theme,
            showTitle = s.showTitle,
            showStatus = s.showStatus,
            status = stringResource(R.string.cinema_status_intro),
            allowSkip = s.allowSkip,
            sound = s.introSound,
            volumePercent = s.introVolume,
            curtains = s.animatedCurtains,
            fade = s.fadeTransition,
            playIntro = true,
            owner = owner,
            onFinished = { preview = false },
            onCancel = { preview = false },
        )
        }
    }
}

@Composable
private fun ThemeCard(theme: CinemaTheme, selected: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    Column(
        Modifier
            .width(148.dp)
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .border(2.dp, if (selected || focused) EnigmaColors.Focus else Color.Transparent, shape)
            .clickable(onClick = onClick)
            .focusable()
            .padding(4.dp),
    ) {
        Image(
            painterResource(themeDrawable(theme)),
            contentDescription = themeLabel(theme),
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().height(84.dp).clip(shape),
        )
        Text(themeLabel(theme), color = EnigmaColors.Text, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
private fun themeLabel(theme: CinemaTheme): String = when (theme) {
    CinemaTheme.CLASSIC -> stringResource(R.string.cinema_theme_classic)
    CinemaTheme.MODERN -> stringResource(R.string.cinema_theme_modern)
    CinemaTheme.GOLD -> stringResource(R.string.cinema_theme_gold)
    CinemaTheme.OLED -> stringResource(R.string.cinema_theme_oled)
}
