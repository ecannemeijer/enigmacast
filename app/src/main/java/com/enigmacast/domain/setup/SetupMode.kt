package com.enigmacast.domain.setup

/**
 * How this TV uses EnigmaCast after the wizard (or after a later change in Settings).
 *
 * Older settings have no value: a paired receiver stays in [RECEIVER] mode, and a
 * finished setup with no receiver is treated as [IPTV_ONLY].
 */
enum class SetupMode {
    RECEIVER,
    IPTV_ONLY,
}

object SetupModePolicy {
    /**
     * The mode in force. Null only while the wizard has not chosen yet and
     * there is no paired receiver and setup is not finished.
     */
    fun effective(setupMode: SetupMode?, hasReceiver: Boolean, setupCompleted: Boolean): SetupMode? {
        if (hasReceiver) return SetupMode.RECEIVER
        if (setupMode != null) return setupMode
        if (setupCompleted) return SetupMode.IPTV_ONLY
        return null
    }

    fun wantReceiver(setupMode: SetupMode?, hasReceiver: Boolean, setupCompleted: Boolean): Boolean =
        effective(setupMode, hasReceiver, setupCompleted) == SetupMode.RECEIVER

    /** No SAT-TV in the menu; receiver search and sync stay off. */
    fun isIptvOnly(setupMode: SetupMode?, hasReceiver: Boolean, setupCompleted: Boolean): Boolean =
        effective(setupMode, hasReceiver, setupCompleted) == SetupMode.IPTV_ONLY
}
