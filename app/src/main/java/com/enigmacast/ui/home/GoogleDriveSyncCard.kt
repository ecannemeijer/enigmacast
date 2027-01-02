@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.enigmacast.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.enigmacast.R
import com.enigmacast.data.gdrive.DeviceCodeResponse
import com.enigmacast.data.gdrive.GoogleDriveAuthStore
import com.enigmacast.data.gdrive.GoogleDriveSyncEngine
import com.enigmacast.data.gdrive.GoogleDriveUiState
import com.enigmacast.data.gdrive.TokenPollResult
import com.enigmacast.domain.gdrive.DriveDisconnectOutcome
import com.enigmacast.domain.gdrive.DriveDisconnectReason
import com.enigmacast.domain.gdrive.GoogleDriveCrypto
import com.enigmacast.domain.profile.photo.QrCode
import com.enigmacast.ui.profile.QrImage
import com.enigmacast.ui.theme.TvTextField
import com.enigmacast.ui.theme.EnigmaColors
import com.enigmacast.ui.theme.EnigmaType
import com.enigmacast.ui.theme.InfoRow
import com.enigmacast.ui.theme.NavigationSoundsForWindow
import com.enigmacast.ui.theme.SettingsCard
import com.enigmacast.ui.theme.TvButton
import com.enigmacast.ui.theme.requestWhenReady
import com.enigmacast.ui.theme.skinShape
import com.enigmacast.ui.theme.skinSurface
import dagger.hilt.android.lifecycle.HiltViewModel
import java.text.DateFormat
import java.util.Date
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface GoogleDriveSignInState {
    data object Closed : GoogleDriveSignInState
    data object RequestingCode : GoogleDriveSignInState
    data class WaitingForUser(
        val response: DeviceCodeResponse,
        val qr: QrCode,
        val expiresAtMs: Long,
    ) : GoogleDriveSignInState
    data object Success : GoogleDriveSignInState
    data object Denied : GoogleDriveSignInState
    data object Expired : GoogleDriveSignInState
    data object InsufficientScope : GoogleDriveSignInState
    data class Error(val message: String) : GoogleDriveSignInState
}

@HiltViewModel
class GoogleDriveSyncViewModel @Inject constructor(
    private val engine: GoogleDriveSyncEngine,
) : ViewModel() {

    val state: StateFlow<GoogleDriveUiState> = engine.state

    private val _signIn = MutableStateFlow<GoogleDriveSignInState>(GoogleDriveSignInState.Closed)
    val signIn: StateFlow<GoogleDriveSignInState> = _signIn.asStateFlow()

    private val _keyDialogOpen = MutableStateFlow(false)
    val keyDialogOpen: StateFlow<Boolean> = _keyDialogOpen.asStateFlow()

    private val _currentKey = MutableStateFlow("")
    val currentKey: StateFlow<String> = _currentKey.asStateFlow()

    private var signInJob: Job? = null
    private var disconnectJob: Job? = null

    fun startSignIn() {
        if (!engine.isConfigured) return
        signInJob?.cancel()
        _signIn.value = GoogleDriveSignInState.RequestingCode
        signInJob = viewModelScope.launch {
            val client = engine.oauthClient()
            val code = try {
                withContext(Dispatchers.IO) { client.requestDeviceCode() }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _signIn.value = GoogleDriveSignInState.Error(e.message ?: "Network error")
                return@launch
            }
            val qr = try {
                QrCode.encode(code.verificationUrl)
            } catch (e: Exception) {
                _signIn.value = GoogleDriveSignInState.Error(e.message ?: "QR error")
                return@launch
            }
            val expiresAtMs = System.currentTimeMillis() + code.expiresInSec * 1000L
            _signIn.value = GoogleDriveSignInState.WaitingForUser(code, qr, expiresAtMs)

            val result = try {
                withContext(Dispatchers.IO) {
                    client.pollUntilComplete(
                        deviceCode = code.deviceCode,
                        initialIntervalSec = code.intervalSec,
                        expiresAtMs = expiresAtMs,
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _signIn.value = GoogleDriveSignInState.Error(e.message ?: "Network error")
                return@launch
            }

            when (result) {
                is TokenPollResult.Authorized -> {
                    if (GoogleDriveAuthStore.hasRequiredScope(result.tokens.scope)) {
                        engine.onAuthorized(result.tokens)
                        _signIn.value = GoogleDriveSignInState.Success
                    } else {
                        _signIn.value = GoogleDriveSignInState.InsufficientScope
                    }
                }
                TokenPollResult.AccessDenied -> _signIn.value = GoogleDriveSignInState.Denied
                TokenPollResult.Expired -> _signIn.value = GoogleDriveSignInState.Expired
                is TokenPollResult.Error -> _signIn.value = GoogleDriveSignInState.Error(
                    if (result.description.isNotBlank()) result.description else result.code,
                )
                TokenPollResult.Pending, TokenPollResult.SlowDown -> _signIn.value = GoogleDriveSignInState.Expired
            }
        }
    }

    fun closeSignIn() {
        signInJob?.cancel()
        signInJob = null
        _signIn.value = GoogleDriveSignInState.Closed
    }

    private val _syncRequestError = MutableStateFlow<String?>(null)
    val syncRequestError: StateFlow<String?> = _syncRequestError.asStateFlow()

    fun syncNow() {
        _syncRequestError.value = null
        viewModelScope.launch {
            when (val outcome = engine.sync(foreground = true, reason = "handmatig")) {
                is com.enigmacast.domain.gdrive.DriveSyncOutcome.Failed -> _syncRequestError.value = outcome.message
                else -> Unit
            }
        }
    }

    private val _disconnectConfirmation = MutableStateFlow<DriveDisconnectOutcome.NeedsConfirmation?>(null)
    val disconnectConfirmation: StateFlow<DriveDisconnectOutcome.NeedsConfirmation?> = _disconnectConfirmation.asStateFlow()

    private var signOutRequested = false
    private val _signOutConfirmation = MutableStateFlow(false)
    val signOutConfirmation: StateFlow<Boolean> = _signOutConfirmation.asStateFlow()

    private val _sourceError = MutableStateFlow<Int?>(null)
    val sourceError: StateFlow<Int?> = _sourceError.asStateFlow()

    private val _focusSelector = MutableStateFlow(0)
    val focusSelector: StateFlow<Int> = _focusSelector.asStateFlow()

    fun selectSource(target: com.enigmacast.domain.gdrive.SyncSource) {
        _sourceError.value = null
        val current = engine.state.value
        val busy = current.switching || disconnectJob?.isActive == true ||
            (current.syncing && target == com.enigmacast.domain.gdrive.SyncSource.GOOGLE_DRIVE)
        when (com.enigmacast.domain.gdrive.SyncSourceMachine.select(current.source, target, engine.isConnected, busy)) {
            com.enigmacast.domain.gdrive.SyncSourceAction.NONE -> Unit
            com.enigmacast.domain.gdrive.SyncSourceAction.LINK_DRIVE -> {
                if (engine.isConfigured) startSignIn()
                else _sourceError.value = R.string.gdrive_not_configured_hint
            }
            com.enigmacast.domain.gdrive.SyncSourceAction.ACTIVATE_DRIVE -> viewModelScope.launch {
                _syncRequestError.value = null
                val activated = withContext(Dispatchers.IO) { engine.activateDrive() }
                if (!activated) _sourceError.value = R.string.sync_source_busy
            }
            com.enigmacast.domain.gdrive.SyncSourceAction.RETURN_TO_RECEIVER -> disconnect()
        }
    }

    fun requestSignOut() {
        if (disconnectJob?.isActive == true || engine.state.value.switching) return
        _signOutConfirmation.value = true
    }

    fun cancelSignOut() {
        _signOutConfirmation.value = false
    }

    fun confirmSignOut() {
        _signOutConfirmation.value = false
        disconnect(signOut = true)
    }

    fun disconnect(force: Boolean = false, signOut: Boolean = false) {
        if (disconnectJob?.isActive == true) return
        _disconnectConfirmation.value = null
        _syncRequestError.value = null
        _sourceError.value = null
        signOutRequested = signOut
        val before = engine.state.value.source
        disconnectJob = viewModelScope.launch {
            val outcome = engine.disconnect(force = force, signOut = signOut)
            if (outcome is DriveDisconnectOutcome.NeedsConfirmation) {
                _disconnectConfirmation.value = outcome
            } else {
                signOutRequested = false
            }
            if (engine.state.value.source != before) _focusSelector.value++
        }
    }

    fun retryDisconnect(force: Boolean = false) = disconnect(force = force, signOut = signOutRequested)

    fun keepDriveLinked() {
        _disconnectConfirmation.value = null
        signOutRequested = false
    }

    fun openKeyDialog() {
        viewModelScope.launch {
            val key = withContext(Dispatchers.IO) { engine.currentSyncKey() }
            _currentKey.value = key
            _keyDialogOpen.value = true
        }
    }

    fun closeKeyDialog() {
        _keyDialogOpen.value = false
    }

    fun saveKey(newKey: String) {
        if (!GoogleDriveCrypto.isValidKey(newKey)) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { engine.saveSyncKey(newKey) }
            _currentKey.value = newKey.trim()
            _keyDialogOpen.value = false
            if (engine.isConnected) {
                if (engine.state.value.source == com.enigmacast.domain.gdrive.SyncSource.GOOGLE_DRIVE) {
                    engine.sync(foreground = true, reason = "sleutel")
                }
            }
        }
    }

    override fun onCleared() {
        signInJob?.cancel()
        super.onCleared()
    }
}

@Composable
fun GoogleDriveSyncCard(
    model: GoogleDriveSyncViewModel = hiltViewModel(),
) {
    val engineState by model.state.collectAsState()
    val syncRequestError by model.syncRequestError.collectAsState()
    val state = if (syncRequestError != null && !engineState.syncing) engineState.copy(lastError = syncRequestError) else engineState
    val signInState by model.signIn.collectAsState()
    val keyDialogOpen by model.keyDialogOpen.collectAsState()
    val currentKey by model.currentKey.collectAsState()
    val disconnectConfirmation by model.disconnectConfirmation.collectAsState()

    val signOutConfirmation by model.signOutConfirmation.collectAsState()

    if (engineState.source != com.enigmacast.domain.gdrive.SyncSource.GOOGLE_DRIVE) {
        InactiveSyncCard(
            title = stringResource(R.string.gdrive_sync_title),
            explanation = stringResource(
                if (engineState.connected) R.string.sync_source_drive_saved
                else R.string.sync_source_drive_inactive,
            ),
        ) {
            if (engineState.syncing) {
                Text(
                    stringResource(R.string.gdrive_status_syncing),
                    color = EnigmaColors.Muted,
                    fontSize = EnigmaType.SettingsDescription,
                )
            }
            if (engineState.connected || engineState.needsRelink) {
                TvButton(
                    compact = true,
                    text = stringResource(R.string.sync_source_sign_out),
                    onClick = { model.requestSignOut() },
                    enabled = !engineState.syncing,
                )
            }
        }
    } else {
    SettingsCard(stringResource(R.string.sync_source_active_title, stringResource(R.string.gdrive_sync_title))) {
        Column(
            Modifier.padding(horizontal = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.gdrive_sync_desc),
                color = EnigmaColors.Muted,
                fontSize = EnigmaType.SettingsDescription,
                lineHeight = EnigmaType.SettingsDescriptionLine,
            )

            val statusText = when {
                !state.configured -> stringResource(R.string.gdrive_status_not_configured)
                state.syncing -> stringResource(
                    when (state.phase) {
                        "reading local data" -> com.enigmacast.R.string.gdrive_phase_local
                        "reading Google Drive", "decrypting Google Drive data" -> com.enigmacast.R.string.gdrive_phase_read
                        "reading receiver data" -> com.enigmacast.R.string.gdrive_phase_receiver
                        "merging receiver data", "merging data" -> com.enigmacast.R.string.gdrive_phase_merge
                        "saving pre-migration backup" -> com.enigmacast.R.string.gdrive_phase_backup
                        "encrypting data" -> com.enigmacast.R.string.gdrive_phase_encrypt
                        "uploading to Google Drive" -> com.enigmacast.R.string.gdrive_phase_upload
                        "applying merged data" -> com.enigmacast.R.string.gdrive_phase_apply
                        "finishing migration", "finishing sync" -> com.enigmacast.R.string.gdrive_phase_finish
                        "switching back to receiver" -> com.enigmacast.R.string.gdrive_phase_return
                        else -> com.enigmacast.R.string.gdrive_status_syncing
                    },
                )
                state.connected -> stringResource(R.string.sync_source_active)
                state.needsRelink -> stringResource(R.string.gdrive_status_relink)
                else -> stringResource(R.string.gdrive_status_disconnected)
            }
            InfoRow(stringResource(R.string.sync_server_status), statusText)

            GoogleDriveReturnStatus(state)

            if (!state.configured) {
                Text(
                    text = stringResource(R.string.gdrive_not_configured_hint),
                    color = EnigmaColors.Muted,
                    fontSize = EnigmaType.SettingsDescription,
                    lineHeight = EnigmaType.SettingsDescriptionLine,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TvButton(
                        compact = true,
                        text = stringResource(R.string.gdrive_sign_in),
                        onClick = {},
                        enabled = false,
                    )
                }
            } else if (!state.connected) {
                if (state.needsRelink && state.receiverConfigured) {
                    TvButton(
                        compact = true,
                        text = stringResource(R.string.gdrive_return_button),
                        onClick = { model.disconnect() },
                        enabled = !state.syncing,
                    )
                }
                if (state.needsRelink) {
                    Text(
                        text = stringResource(R.string.gdrive_relink_hint),
                        color = EnigmaColors.Muted,
                        fontSize = EnigmaType.SettingsDescription,
                        lineHeight = EnigmaType.SettingsDescriptionLine,
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TvButton(
                        compact = true,
                        text = stringResource(R.string.gdrive_sign_in),
                        onClick = { model.startSignIn() },
                    )
                    TvButton(
                        compact = true,
                        text = stringResource(R.string.gdrive_sync_key_button),
                        onClick = { model.openKeyDialog() },
                    )
                }
            } else {
                val lastSyncText = if (state.lastSyncMs > 0L) {
                    DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(state.lastSyncMs))
                } else {
                    stringResource(R.string.sync_never)
                }
                InfoRow(stringResource(R.string.gdrive_last_sync), lastSyncText)

                if (state.migrationPendingOffline) {
                    InfoRow(
                        stringResource(R.string.gdrive_migration_label),
                        stringResource(R.string.gdrive_migration_receiver_offline),
                    )
                } else if (state.migrationDone && state.migrationItemCount > 0) {
                    InfoRow(
                        stringResource(R.string.gdrive_migration_label),
                        stringResource(R.string.gdrive_migration_done, state.migrationItemCount),
                    )
                }

                if (state.wrongKey) {
                    Text(
                        text = stringResource(R.string.gdrive_wrong_key_error),
                        color = EnigmaColors.Danger,
                        fontSize = EnigmaType.SettingsDescription,
                        lineHeight = EnigmaType.SettingsDescriptionLine,
                    )
                } else if (!state.lastError.isNullOrBlank()) {
                    Text(
                        text = stringResource(R.string.gdrive_sync_error, state.lastError.orEmpty()),
                        color = EnigmaColors.Danger,
                        fontSize = EnigmaType.SettingsDescription,
                        lineHeight = EnigmaType.SettingsDescriptionLine,
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TvButton(
                        compact = true,
                        text = stringResource(R.string.gdrive_sync_now),
                        onClick = { model.syncNow() },
                        enabled = !state.syncing,
                    )
                    TvButton(
                        compact = true,
                        text = stringResource(R.string.gdrive_sync_key_button),
                        onClick = { model.openKeyDialog() },
                        enabled = !state.syncing,
                    )
                    TvButton(
                        compact = true,
                        text = stringResource(R.string.sync_source_sign_out),
                        onClick = { model.requestSignOut() },
                        enabled = !state.syncing,
                    )
                }
            }
        }
    }

    }

    if (signOutConfirmation) {
        com.enigmacast.ui.theme.TvConfirmDialog(
            title = stringResource(R.string.sync_source_sign_out),
            message = stringResource(
                if (engineState.source == com.enigmacast.domain.gdrive.SyncSource.GOOGLE_DRIVE)
                    R.string.sync_source_sign_out_active
                else R.string.sync_source_sign_out_saved,
            ),
            confirmLabel = stringResource(R.string.sync_source_sign_out),
            dismissLabel = stringResource(R.string.sync_source_cancel),
            onConfirm = { model.confirmSignOut() },
            onDismiss = { model.cancelSignOut() },
            destructive = true,
            focusConfirm = false,
            settingsButtons = true,
        )
    }

    if (signInState !is GoogleDriveSignInState.Closed) {
        GoogleDriveSignInDialog(
            state = signInState,
            onRetry = { model.startSignIn() },
            onClose = { model.closeSignIn() },
        )
    }

    if (disconnectConfirmation != null) {
        GoogleDriveDisconnectDialog(
            confirmation = disconnectConfirmation!!,
            onKeepLinked = { model.keepDriveLinked() },
            onRetry = { model.retryDisconnect() },
            onDisconnectAnyway = { model.retryDisconnect(force = true) },
        )
    }

    if (keyDialogOpen) {
        GoogleDriveKeyDialog(
            currentKey = currentKey,
            onSave = { model.saveKey(it) },
            onClose = { model.closeKeyDialog() },
        )
    }
}

@Composable
private fun GoogleDriveSignInDialog(
    state: GoogleDriveSignInState,
    onRetry: () -> Unit,
    onClose: () -> Unit,
) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        NavigationSoundsForWindow()
        val primaryFocus = remember { FocusRequester() }
        val closeFocus = remember { FocusRequester() }
        LaunchedEffect(state) {
            when (state) {
                is GoogleDriveSignInState.Denied,
                is GoogleDriveSignInState.InsufficientScope,
                is GoogleDriveSignInState.Expired,
                is GoogleDriveSignInState.Error,
                -> primaryFocus.requestWhenReady()
                else -> closeFocus.requestWhenReady()
            }
        }

        Column(
            modifier = Modifier
                .width(520.dp)
                .skinSurface(EnigmaColors.Selected, skinShape(14.dp))
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.gdrive_qr_title),
                color = EnigmaColors.Text,
                fontSize = EnigmaType.SettingsTitle,
                fontWeight = EnigmaType.Strong,
                textAlign = TextAlign.Center,
            )

            when (state) {
                GoogleDriveSignInState.Closed -> Unit
                GoogleDriveSignInState.RequestingCode -> {
                    Text(
                        text = stringResource(R.string.gdrive_qr_requesting),
                        color = EnigmaColors.Muted,
                        fontSize = EnigmaType.SettingsDescription,
                        lineHeight = EnigmaType.SettingsDescriptionLine,
                        textAlign = TextAlign.Center,
                    )
                }
                is GoogleDriveSignInState.WaitingForUser -> {
                    Text(
                        text = stringResource(R.string.gdrive_qr_instructions),
                        color = EnigmaColors.Muted,
                        fontSize = EnigmaType.SettingsDescription,
                        lineHeight = EnigmaType.SettingsDescriptionLine,
                        textAlign = TextAlign.Center,
                    )
                    QrImage(qr = state.qr, modifier = Modifier.size(180.dp))
                    Text(
                        text = state.response.userCode,
                        color = EnigmaColors.Text,
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 4.sp,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = state.response.verificationUrl,
                        color = EnigmaColors.Muted,
                        fontSize = EnigmaType.SettingsTitle,
                        textAlign = TextAlign.Center,
                    )
                    GoogleDriveCountdown(state.expiresAtMs)
                }
                GoogleDriveSignInState.Success -> {
                    Text(
                        text = stringResource(R.string.gdrive_qr_success),
                        color = EnigmaColors.Text,
                        fontSize = EnigmaType.SettingsTitle,
                        textAlign = TextAlign.Center,
                    )
                }
                GoogleDriveSignInState.Denied -> {
                    Text(
                        text = stringResource(R.string.gdrive_qr_denied),
                        color = EnigmaColors.Danger,
                        fontSize = EnigmaType.SettingsTitle,
                        textAlign = TextAlign.Center,
                    )
                }
                GoogleDriveSignInState.Expired -> {
                    Text(
                        text = stringResource(R.string.gdrive_qr_expired),
                        color = EnigmaColors.Danger,
                        fontSize = EnigmaType.SettingsTitle,
                        textAlign = TextAlign.Center,
                    )
                }
                GoogleDriveSignInState.InsufficientScope -> {
                    Text(
                        text = stringResource(R.string.gdrive_relink_hint),
                        color = EnigmaColors.Danger,
                        fontSize = EnigmaType.SettingsDescription,
                        lineHeight = EnigmaType.SettingsDescriptionLine,
                        textAlign = TextAlign.Center,
                    )
                }
                is GoogleDriveSignInState.Error -> {
                    Text(
                        text = stringResource(R.string.gdrive_sync_error, state.message),
                        color = EnigmaColors.Danger,
                        fontSize = EnigmaType.SettingsDescription,
                        lineHeight = EnigmaType.SettingsDescriptionLine,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                if (state is GoogleDriveSignInState.Denied ||
                    state is GoogleDriveSignInState.InsufficientScope ||
                    state is GoogleDriveSignInState.Expired ||
                    state is GoogleDriveSignInState.Error
                ) {
                    TvButton(
                        text = stringResource(R.string.gdrive_qr_retry),
                        onClick = onRetry,
                        enabled = true,
                        compact = true,
                        modifier = Modifier.focusRequester(primaryFocus),
                    )
                }
                TvButton(
                    text = stringResource(R.string.close),
                    onClick = onClose,
                    enabled = true,
                    compact = true,
                    modifier = Modifier.focusRequester(closeFocus),
                )
            }
        }
    }
}

@Composable
private fun GoogleDriveCountdown(expiresAtMs: Long) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(expiresAtMs) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1_000L)
        }
    }
    val left = ((expiresAtMs - now).coerceAtLeast(0L) / 1000L).toInt()
    Text(
        text = stringResource(R.string.profile_photo_qr_expires, left / 60, left % 60),
        color = EnigmaColors.Muted,
        fontSize = EnigmaType.SettingsDescription,
        lineHeight = EnigmaType.SettingsDescriptionLine,
    )
}

@Composable
private fun GoogleDriveReturnStatus(state: GoogleDriveUiState) {
    val text = when (state.returnResult) {
        "returned" -> stringResource(R.string.gdrive_return_done, state.returnedItems)
        "forced" -> stringResource(R.string.gdrive_return_forced)
        "waiting" -> stringResource(R.string.gdrive_return_waiting)
        "failed" -> stringResource(R.string.gdrive_return_failed)
        else -> null
    }
    if (text != null) {
        Text(
            text = text,
            color = EnigmaColors.Text,
            fontSize = EnigmaType.SettingsDescription,
            lineHeight = EnigmaType.SettingsDescriptionLine,
        )
    }
}

@Composable
private fun GoogleDriveDisconnectDialog(
    confirmation: DriveDisconnectOutcome.NeedsConfirmation,
    onKeepLinked: () -> Unit,
    onRetry: () -> Unit,
    onDisconnectAnyway: () -> Unit,
) {
    Dialog(
        onDismissRequest = onKeepLinked,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        NavigationSoundsForWindow()
        val keepFocus = remember { FocusRequester() }
        LaunchedEffect(Unit) { keepFocus.requestWhenReady() }
        Column(
            modifier = Modifier
                .width(520.dp)
                .skinSurface(EnigmaColors.Selected, skinShape(14.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val receiver = confirmation.reason == DriveDisconnectReason.ReceiverUnavailable
            Text(
                text = stringResource(if (receiver) R.string.gdrive_return_receiver_title else R.string.gdrive_return_drive_title),
                color = EnigmaColors.Text,
                fontSize = EnigmaType.SettingsTitle,
                fontWeight = EnigmaType.Strong,
            )
            Text(
                text = stringResource(if (receiver) R.string.gdrive_return_receiver_message else R.string.gdrive_return_drive_message),
                color = EnigmaColors.Muted,
                fontSize = EnigmaType.SettingsDescription,
                lineHeight = EnigmaType.SettingsDescriptionLine,
            )
            if (confirmation.detail.isNotBlank()) {
                Text(
                    text = confirmation.detail,
                    color = EnigmaColors.Muted,
                    fontSize = EnigmaType.SettingsDescription,
                    lineHeight = EnigmaType.SettingsDescriptionLine,
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TvButton(
                    text = stringResource(R.string.gdrive_return_keep),
                    onClick = onKeepLinked,
                    enabled = true,
                    compact = true,
                    modifier = Modifier.fillMaxWidth().focusRequester(keepFocus),
                )
                TvButton(
                    text = stringResource(R.string.gdrive_return_retry),
                    onClick = onRetry,
                    enabled = true,
                    compact = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                TvButton(
                    text = stringResource(R.string.gdrive_return_anyway),
                    onClick = onDisconnectAnyway,
                    enabled = true,
                    compact = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun GoogleDriveKeyDialog(
    currentKey: String,
    onSave: (String) -> Unit,
    onClose: () -> Unit,
) {
    var input by remember(currentKey) { mutableStateOf(currentKey) }
    val valid = GoogleDriveCrypto.isValidKey(input)

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        NavigationSoundsForWindow()
        val closeFocus = remember { FocusRequester() }
        val saveFocus = remember { FocusRequester() }
        val fieldFocus = remember { FocusRequester() }
        LaunchedEffect(Unit) { closeFocus.requestWhenReady() }

        Column(
            modifier = Modifier
                .width(520.dp)
                .skinSurface(EnigmaColors.Selected, skinShape(14.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.gdrive_sync_key_title),
                color = EnigmaColors.Text,
                fontSize = EnigmaType.SettingsTitle,
                fontWeight = EnigmaType.Strong,
            )
            Text(
                text = stringResource(R.string.gdrive_sync_key_desc),
                color = EnigmaColors.Muted,
                fontSize = EnigmaType.SettingsDescription,
                lineHeight = EnigmaType.SettingsDescriptionLine,
            )
            if (currentKey.isNotBlank()) {
                Text(
                    text = currentKey,
                    color = EnigmaColors.Text,
                    fontSize = EnigmaType.Label,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 2.sp,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                )
            }
            TvTextField(
                label = stringResource(R.string.gdrive_sync_key_input_label),
                value = input,
                onValueChange = { input = it },
                monospace = true,
                fieldFocus = fieldFocus,
                shareWithCompanion = false,
                modifier = Modifier
                    .fillMaxWidth()
                    .onPreviewKeyEvent { event ->
                        if (event.key == Key.DirectionDown || event.key == Key.DirectionLeft) {
                            if (event.type == KeyEventType.KeyDown) {
                                val target = if (valid) saveFocus else closeFocus
                                if (runCatching { target.requestFocus() }.isFailure) {
                                    runCatching { closeFocus.requestFocus() }
                                }
                            }
                            true
                        } else {
                            false
                        }
                    },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                TvButton(
                    text = stringResource(R.string.gdrive_sync_key_save),
                    onClick = { onSave(input) },
                    enabled = valid,
                    compact = true,
                    modifier = Modifier
                        .focusRequester(saveFocus)
                        .focusProperties { up = fieldFocus },
                )
                TvButton(
                    text = stringResource(R.string.close),
                    onClick = onClose,
                    enabled = true,
                    compact = true,
                    modifier = Modifier
                        .focusRequester(closeFocus)
                        .focusProperties { up = fieldFocus },
                )
            }
        }
    }
}
