package com.enigmacast.domain.player

import com.enigmacast.domain.model.AutoFrameRateMode

/**
 * Automatic frame rate when the user never chose it: on a TV "Start" (films at 24 Hz instead of
 * the 3:2 judder of 24 fps on a 60 Hz panel), elsewhere off. An explicit choice always wins.
 */
object FrameRateDefaults {
    /** Set once at app start from the leanback / television system features. */
    @Volatile
    var television: Boolean = false

    fun default(television: Boolean): AutoFrameRateMode = if (television) AutoFrameRateMode.START else AutoFrameRateMode.OFF

    fun effective(choice: AutoFrameRateMode?, television: Boolean): AutoFrameRateMode = choice ?: default(television)
}