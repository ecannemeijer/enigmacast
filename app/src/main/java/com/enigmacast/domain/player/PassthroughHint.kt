package com.enigmacast.domain.player

/**
 * One hint (never a settings change) when a soundbar or AV receiver is connected, HDMI
 * passthrough is off and the film's sound is a format such a device decodes itself.
 */
object PassthroughHint {
    private val ENCODED = mapOf(
        "audio/ac3" to "Dolby Digital",
        "audio/eac3" to "Dolby Digital Plus",
        "audio/eac3-joc" to "Dolby Atmos",
        "audio/ac4" to "Dolby AC-4",
        "audio/true-hd" to "Dolby TrueHD",
        "audio/vnd.dts" to "DTS",
        "audio/vnd.dts.hd" to "DTS-HD",
        "audio/vnd.dts.hd;profile=lbr" to "DTS Express",
        "audio/vnd.dts.uhd;profile=p2" to "DTS:X",
    )

    /** "DTS", "Dolby TrueHD", … for a format worth sending undecoded; null otherwise. */
    fun codecName(mime: String?): String? = mime?.lowercase()?.let { ENCODED[it] }

    fun shouldShow(passthroughOn: Boolean, mime: String?, externalAudio: Boolean, shownBefore: Boolean): Boolean =
        !passthroughOn && externalAudio && !shownBefore && codecName(mime) != null
}