package com.enigmacast.ui.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.enigmacast.R
import com.enigmacast.domain.films.CountryResolver
import com.enigmacast.domain.films.EveningFit
import com.enigmacast.ui.settings.SettingsViewModel
import com.enigmacast.ui.theme.ValueSetting
import com.enigmacast.ui.theme.SettingsCard
import com.enigmacast.ui.theme.TvTextField

/** Settings › General › Home page: the country for the film rows and an optional own TMDB key. */
@Composable
fun HomeFilmSettingsCard(
    model: HomeFilmsViewModel = hiltViewModel(),
    settingsModel: SettingsViewModel = hiltViewModel(),
) {
    val values by model.homeSettings.values.collectAsStateWithLifecycle()
    val appSettings by settingsModel.settings.collectAsStateWithLifecycle()
    val codes = listOf(CountryResolver.AUTO) + CountryResolver.CHOICES
    val labels = listOf(stringResource(R.string.home_country_auto)) + CountryResolver.CHOICES.map { if (it == "GB") "UK" else it }
    SettingsCard(stringResource(R.string.settings_home)) {
        ValueSetting(
            title = stringResource(R.string.home_country),
            description = stringResource(R.string.home_country_desc),
            options = labels,
            selectedIndex = codes.indexOf(values.country).coerceAtLeast(0),
            onSelect = { index -> model.setCountry(codes[index]) },
        )
        val windChoices = EveningFit.CHOICES
        val windLabels = windChoices.map { minutes ->
            if (minutes == EveningFit.OFF) stringResource(R.string.home_wind_down_off) else EveningFit.clockLabel(minutes)
        }
        ValueSetting(
            title = stringResource(R.string.home_wind_down),
            description = stringResource(R.string.home_wind_down_desc),
            options = windLabels,
            selectedIndex = windChoices.indexOf(model.windDownMinutes).coerceAtLeast(0),
            onSelect = { index -> model.setWindDown(windChoices[index]) },
        )
        val quietChoices = EveningFit.CHOICES
        val quietLabels = quietChoices.map { minutes ->
            if (minutes == EveningFit.OFF) stringResource(R.string.home_wind_down_off) else EveningFit.clockLabel(minutes)
        }
        ValueSetting(
            title = stringResource(R.string.autoswitch_quiet_start),
            description = stringResource(R.string.autoswitch_quiet_desc),
            options = quietLabels,
            selectedIndex = quietChoices.indexOf(appSettings.autoSwitchQuietStartMinutes).coerceAtLeast(0),
            onSelect = { settingsModel.setAutoSwitchQuietStart(quietChoices[it]) },
        )
        ValueSetting(
            title = stringResource(R.string.autoswitch_quiet_end),
            description = stringResource(R.string.autoswitch_quiet_desc),
            options = quietLabels,
            selectedIndex = quietChoices.indexOf(appSettings.autoSwitchQuietEndMinutes).coerceAtLeast(0),
            onSelect = { settingsModel.setAutoSwitchQuietEnd(quietChoices[it]) },
        )
        HomeBouquetsRow()
        TvTextField(
            label = stringResource(R.string.home_tmdb_key),
            value = values.tmdbKey,
            onValueChange = model::setTmdbKey,
        )
    }
}
