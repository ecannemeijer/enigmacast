package com.enigmacast.domain.player

import kotlinx.serialization.Serializable

/**
 * How surround sound leaves the TV / box.
 * - [AUTO]: pass an encoded format (AC3, E-AC3, DTS, TrueHD, …) through over HDMI when the
 *   connected sink (soundbar, AV receiver, TV) reports it can take it, otherwise decode it here.
 *   This is what other players do by default.
 * - [ON]: always offer encoded formats to HDMI (the sink decides; unsupported ones are decoded).
 * - [OFF]: decode everything here to PCM.
 */
@Serializable
enum class AudioOutputMode {
    AUTO, ON, OFF;

    companion object {
        /**
         * The mode in effect. [choice] is the explicit new choice; [legacyOn] is the old on/off
         * value: on was only ever stored by a user who chose HDMI, off was the default and was
         * not stored, so anything but a stored on becomes [AUTO].
         */
        fun effective(choice: AudioOutputMode?, legacyOn: Boolean?): AudioOutputMode =
            choice ?: if (legacyOn == true) ON else AUTO
    }
}