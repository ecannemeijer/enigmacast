package com.enigmacast.playback

import com.enigmacast.domain.diary.VodNow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The film or series episode a VOD player has open, and whether it is really playing.
 * The watch diary counts playing time from this, so pauses and seeks do not add time.
 */
@Singleton
class VodPlaybackSignal @Inject constructor() {
    data class State(val item: VodNow?, val playing: Boolean)

    private val _state = MutableStateFlow(State(null, false))
    val state: StateFlow<State> = _state.asStateFlow()

    /** The open film or episode changed (null: none, live TV or stopped). */
    @Synchronized
    fun setItem(item: VodNow?) {
        val cur = _state.value
        if (cur.item == item) return
        _state.value = State(item, if (item == null) false else cur.playing)
    }

    @Synchronized
    fun setPlaying(playing: Boolean) {
        val cur = _state.value
        _state.value = cur.copy(playing = playing && cur.item != null)
    }

    @Synchronized
    fun clear() {
        _state.value = State(null, false)
    }
}