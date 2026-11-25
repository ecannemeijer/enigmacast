package com.enigmacast.domain.setup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SetupModePolicyTest {
    @Test
    fun pairedReceiverAlwaysReceiverMode() {
        assertEquals(SetupMode.RECEIVER, SetupModePolicy.effective(null, true, true))
        assertEquals(SetupMode.RECEIVER, SetupModePolicy.effective(SetupMode.IPTV_ONLY, true, true))
        assertTrue(SetupModePolicy.wantReceiver(null, true, false))
        assertFalse(SetupModePolicy.isIptvOnly(SetupMode.IPTV_ONLY, true, true))
    }

    @Test
    fun finishedSetupWithoutReceiverIsIptvOnly() {
        assertEquals(SetupMode.IPTV_ONLY, SetupModePolicy.effective(null, false, true))
        assertTrue(SetupModePolicy.isIptvOnly(null, false, true))
        assertFalse(SetupModePolicy.wantReceiver(null, false, true))
    }

    @Test
    fun unfinishedWizardHasNoModeYet() {
        assertNull(SetupModePolicy.effective(null, false, false))
        assertFalse(SetupModePolicy.wantReceiver(null, false, false))
        assertFalse(SetupModePolicy.isIptvOnly(null, false, false))
    }

    @Test
    fun explicitWizardChoiceIsKeptUntilAReceiverIsPaired() {
        assertEquals(SetupMode.IPTV_ONLY, SetupModePolicy.effective(SetupMode.IPTV_ONLY, false, true))
        assertEquals(SetupMode.RECEIVER, SetupModePolicy.effective(SetupMode.RECEIVER, false, true))
        assertTrue(SetupModePolicy.wantReceiver(SetupMode.RECEIVER, false, false))
    }
}
