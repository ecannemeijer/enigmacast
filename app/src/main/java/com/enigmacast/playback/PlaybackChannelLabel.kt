package com.enigmacast.playback

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** Current live channel for local watch diary ticks. */
@Singleton
class PlaybackChannelLabel @Inject constructor() {
    private val _key = MutableStateFlow("")
    val key: StateFlow<String> = _key.asStateFlow()
    private val _name = MutableStateFlow("")
    val name: StateFlow<String> = _name.asStateFlow()

    fun set(channelKey: String, channelName: String) {
        _key.value = channelKey
        _name.value = channelName
    }

    fun clear() {
        _key.value = ""
        _name.value = ""
    }
}