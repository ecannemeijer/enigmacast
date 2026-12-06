package com.enigmacast.playback

import com.enigmacast.data.settings.SettingsRepository
import com.enigmacast.domain.hotel.HotelRuntime
import com.enigmacast.domain.player.PresencePolicy
import com.enigmacast.util.EnigmaLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Asks once when playback has had no key for the configured stretch. The dialog stays until
 * the viewer answers. Hotel mode never asks. Off (the default) does nothing.
 */
@Singleton
class PresenceWatch @Inject constructor(
    private val playbackOwner: PlaybackOwner,
    settings: SettingsRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _asking = MutableStateFlow(false)
    val asking: StateFlow<Boolean> = _asking.asStateFlow()

    private var minutes = PresencePolicy.OFF
    private var playingSinceMs = 0L
    private var lastInputMs = 0L
    private var playingGeneration = 0

    init {
        scope.launch {
            settings.settings.collect {
                minutes = PresencePolicy.sanitize(it.presenceMinutes)
                if (minutes == PresencePolicy.OFF) _asking.value = false
            }
        }
        scope.launch {
            HotelRuntime.state.collect { if (it.enabled) _asking.value = false }
        }
        scope.launch {
            playbackOwner.hold.collect { hold ->
                if (hold.owner == null) {
                    playingSinceMs = 0L
                    _asking.value = false
                } else if (hold.generation != playingGeneration) {
                    playingGeneration = hold.generation
                    playingSinceMs = System.currentTimeMillis()
                    if (lastInputMs == 0L) lastInputMs = playingSinceMs
                }
            }
        }
        scope.launch {
            while (isActive) {
                delay(CHECK_MS)
                tick(System.currentTimeMillis())
            }
        }
    }

    /** A key arrived. An open question stays open; the answer is the dialog, not the key. */
    fun noteInput(nowMs: Long = System.currentTimeMillis()) {
        lastInputMs = nowMs
    }

    /** Still watching: the quiet stretch starts again from now. */
    fun stillWatching(nowMs: Long = System.currentTimeMillis()) {
        lastInputMs = nowMs
        _asking.value = false
        EnigmaLog.player("presence stay")
    }

    /** The question is going away because playback is closing. Does not log a stay. */
    fun dismiss() {
        _asking.value = false
    }

    internal fun tick(nowMs: Long) {
        if (minutes == PresencePolicy.OFF || HotelRuntime.active) {
            if (_asking.value) _asking.value = false
            return
        }
        if (_asking.value || playingSinceMs == 0L) return
        if (PresencePolicy.due(minutes, playingSinceMs, lastInputMs, nowMs)) {
            EnigmaLog.player("presence ask")
            _asking.value = true
        }
    }

    private companion object {
        const val CHECK_MS = 15_000L
    }
}
