@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.enigmacast.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.enigmacast.R
import com.enigmacast.domain.gdrive.SyncSource
import com.enigmacast.ui.theme.EnigmaColors
import com.enigmacast.ui.theme.EnigmaType
import com.enigmacast.ui.theme.SettingsCard
import com.enigmacast.ui.theme.TvButton
import com.enigmacast.ui.theme.requestWhenReady

@Composable
fun SyncSourceSettings() {
    SyncSourceSelector()
    SyncServerCard()
    GoogleDriveSyncCard()
}

@Composable
fun SyncSourceSelector(model: GoogleDriveSyncViewModel = hiltViewModel()) {
    val state by model.state.collectAsState()
    val error by model.sourceError.collectAsState()
    val focusEvent by model.focusSelector.collectAsState()
    val receiverFocus = remember { FocusRequester() }
    val driveFocus = remember { FocusRequester() }
    val initialEvent = remember { focusEvent }
    var handledEvent by remember { mutableStateOf(initialEvent) }

    LaunchedEffect(focusEvent) {
        if (focusEvent != handledEvent) {
            handledEvent = focusEvent
            (if (state.source == SyncSource.GOOGLE_DRIVE) driveFocus else receiverFocus).requestWhenReady()
        }
    }

    SettingsCard(stringResource(R.string.sync_source_title)) {
        Column(Modifier.padding(horizontal = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(R.string.sync_source_description),
                color = EnigmaColors.Muted,
                fontSize = EnigmaType.SettingsDescription,
                lineHeight = EnigmaType.SettingsDescriptionLine,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                SyncSource.values().forEach { source ->
                    val active = state.source == source
                    val label = stringResource(
                        if (source == SyncSource.RECEIVER) R.string.sync_source_receiver else R.string.sync_source_drive,
                    )
                    TvButton(
                        compact = true,
                        text = if (active) stringResource(R.string.sync_source_selected, label) else label,
                        onClick = { model.selectSource(source) },
                        modifier = Modifier
                            .focusRequester(if (source == SyncSource.RECEIVER) receiverFocus else driveFocus)
                            .semantics { selected = active },
                    )
                }
            }
            if (state.switching) {
                Text(
                    text = stringResource(R.string.gdrive_phase_return),
                    color = EnigmaColors.Text,
                    fontSize = EnigmaType.SettingsDescription,
                    lineHeight = EnigmaType.SettingsDescriptionLine,
                )
            } else if (state.source == SyncSource.RECEIVER && state.returnResult in listOf("returned", "forced")) {
                Text(
                    text = if (state.returnResult == "returned") {
                        stringResource(R.string.gdrive_return_done, state.returnedItems)
                    } else {
                        stringResource(R.string.gdrive_return_forced)
                    },
                    color = EnigmaColors.Muted,
                    fontSize = EnigmaType.SettingsDescription,
                    lineHeight = EnigmaType.SettingsDescriptionLine,
                )
            }
            error?.let {
                Text(
                    text = stringResource(it),
                    color = EnigmaColors.Danger,
                    fontSize = EnigmaType.SettingsDescription,
                    lineHeight = EnigmaType.SettingsDescriptionLine,
                )
            }
        }
    }
}

@Composable
internal fun InactiveSyncCard(
    title: String,
    explanation: String,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    SettingsCard(stringResource(R.string.sync_source_inactive_title, title)) {
        Column(Modifier.padding(horizontal = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = explanation,
                modifier = Modifier.fillMaxWidth().alpha(0.7f),
                color = EnigmaColors.Muted,
                fontSize = EnigmaType.SettingsDescription,
                lineHeight = EnigmaType.SettingsDescriptionLine,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            content?.invoke(this)
        }
    }
}
