package com.enigmacast.domain.setup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SetupStepTest {
    private val plain = SetupConditions(accountRequired = true, hasReceiver = true)
    private val free = SetupConditions(accountRequired = false, hasReceiver = true)

    @Test fun freeModeHidesTheAccountStep() {
        assertEquals(
            listOf(SetupStep.WELCOME, SetupStep.RECEIVER, SetupStep.IPTV_PROVIDER, SetupStep.VIEWING, SetupStep.DONE),
            SetupFlow.steps(free),
        )
        assertEquals(SetupStep.DONE, SetupFlow.next(SetupStep.VIEWING, free))
        assertEquals(1 to 5, SetupFlow.position(SetupStep.WELCOME, free))
    }

    @Test fun standardPathHasSixSteps() {
        assertEquals(
            listOf(SetupStep.WELCOME, SetupStep.RECEIVER, SetupStep.IPTV_PROVIDER, SetupStep.VIEWING, SetupStep.ACCOUNT, SetupStep.DONE),
            SetupFlow.steps(plain),
        )
    }

    @Test fun syncAndIptvOnlyWhenOffered() {
        val sync = SetupConditions(syncOffered = true, accountRequired = true, hasReceiver = true)
        assertEquals(
            listOf(SetupStep.WELCOME, SetupStep.RECEIVER, SetupStep.IPTV_PROVIDER, SetupStep.SYNC_LINK, SetupStep.VIEWING, SetupStep.ACCOUNT, SetupStep.DONE),
            SetupFlow.steps(sync),
        )
        val both = SetupConditions(syncOffered = true, iptvOffered = true, paired = true, hasReceiver = true)
        assertEquals(SetupStep.IPTV_PROVIDER, SetupFlow.next(SetupStep.RECEIVER, both))
        assertEquals(SetupStep.SYNC_LINK, SetupFlow.next(SetupStep.IPTV_PROVIDER, both))
        assertEquals(SetupStep.IPTV_OFFER, SetupFlow.next(SetupStep.SYNC_LINK, both))
        assertEquals(SetupStep.VIEWING, SetupFlow.next(SetupStep.IPTV_OFFER, both))
        // Paired before the wizard: no sync step, but the IPTV offer still shows after the provider step.
        val prePaired = SetupConditions(iptvOffered = true, paired = true, hasReceiver = true)
        assertEquals(SetupStep.IPTV_PROVIDER, SetupFlow.next(SetupStep.RECEIVER, prePaired))
        assertEquals(SetupStep.IPTV_OFFER, SetupFlow.next(SetupStep.IPTV_PROVIDER, prePaired))
        assertEquals(SetupStep.IPTV_PROVIDER, SetupFlow.previous(SetupStep.IPTV_OFFER, prePaired))
    }

    @Test fun nextAndPreviousSkipOmittedSteps() {
        assertEquals(SetupStep.RECEIVER, SetupFlow.next(SetupStep.WELCOME, plain))
        assertEquals(SetupStep.IPTV_PROVIDER, SetupFlow.next(SetupStep.RECEIVER, plain))
        assertEquals(SetupStep.VIEWING, SetupFlow.next(SetupStep.IPTV_PROVIDER, plain))
        assertEquals(SetupStep.ACCOUNT, SetupFlow.next(SetupStep.VIEWING, plain))
        assertEquals(SetupStep.DONE, SetupFlow.next(SetupStep.ACCOUNT, plain))
        assertEquals(SetupStep.DONE, SetupFlow.next(SetupStep.DONE, plain))
        assertNull(SetupFlow.previous(SetupStep.WELCOME, plain))
        assertEquals(SetupStep.IPTV_PROVIDER, SetupFlow.previous(SetupStep.VIEWING, plain))
        assertEquals(SetupStep.VIEWING, SetupFlow.previous(SetupStep.ACCOUNT, plain))
    }

    @Test fun leavingAStepThatJustDisappearedGoesOn() {
        // The sync search ended without a server while its step was on screen.
        assertEquals(SetupStep.VIEWING, SetupFlow.next(SetupStep.SYNC_LINK, plain))
        assertEquals(SetupStep.IPTV_PROVIDER, SetupFlow.previous(SetupStep.SYNC_LINK, plain))
        assertEquals(SetupStep.VIEWING, SetupFlow.next(SetupStep.IPTV_OFFER, plain))
    }

    @Test fun extrasComeFromAndReturnToDone() {
        assertEquals(listOf(SetupStep.PROFILE, SetupStep.BOUQUETS), SetupFlow.extras(SetupConditions(hasReceiver = true)))
        assertEquals(listOf(SetupStep.BOUQUETS), SetupFlow.extras(SetupConditions(paired = true, hasReceiver = true)))
        assertEquals(listOf(SetupStep.PROFILE), SetupFlow.extras(SetupConditions(accountRequired = true, hasReceiver = false)))
        assertEquals(listOf(SetupStep.PROFILE, SetupStep.BOUQUETS), SetupFlow.extras(plain))
        SetupStep.entries.filter { it.extra }.forEach {
            assertEquals(SetupStep.DONE, SetupFlow.next(it, plain))
            assertEquals(SetupStep.DONE, SetupFlow.previous(it, plain))
            assertNull(SetupFlow.position(it, plain))
            assertFalse(it in SetupFlow.steps(plain))
        }
    }

    @Test fun progressCountsOnlyShownSteps() {
        assertEquals(1 to 6, SetupFlow.position(SetupStep.WELCOME, plain))
        assertEquals(4 to 6, SetupFlow.position(SetupStep.VIEWING, plain))
        assertEquals(6 to 6, SetupFlow.position(SetupStep.DONE, plain))
        val sync = SetupConditions(syncOffered = true, iptvOffered = true, accountRequired = true, hasReceiver = true)
        assertEquals(4 to 8, SetupFlow.position(SetupStep.SYNC_LINK, sync))
        assertEquals(6 to 8, SetupFlow.position(SetupStep.VIEWING, sync))
        // A step that just dropped out keeps a sensible number until the wizard moves on.
        assertEquals(4 to 6, SetupFlow.position(SetupStep.SYNC_LINK, plain))
    }

    @Test fun skippableSteps() {
        assertEquals(
            setOf(SetupStep.RECEIVER, SetupStep.IPTV_PROVIDER, SetupStep.SYNC_LINK, SetupStep.IPTV_OFFER, SetupStep.ACCOUNT, SetupStep.PROFILE, SetupStep.BOUQUETS),
            SetupStep.entries.filter { it.optional }.toSet(),
        )
        assertTrue(SetupStep.RECEIVER.optional)
        assertTrue(SetupStep.IPTV_PROVIDER.optional)
        assertFalse(SetupStep.WELCOME.optional)
        assertFalse(SetupStep.MODE.optional)
    }

    @Test fun onlyFreshInstallsSeeTheWizard() {
        assertTrue(SetupStep.showOnStart(0))
        assertFalse(SetupStep.showOnStart(1))
    }

    @Test fun startGate() {
        assertEquals(Start.SETUP, SetupStep.startScreen(receiverCount = 0, completed = false))
        // Setup finished without a receiver: IPTV-only opens on the dashboard, not the connection screen.
        assertEquals(Start.DASHBOARD, SetupStep.startScreen(receiverCount = 0, completed = true))
        assertEquals(Start.DASHBOARD, SetupStep.startScreen(receiverCount = 1, completed = false))
        assertEquals(Start.DASHBOARD, SetupStep.startScreen(receiverCount = 2, completed = true))
        assertFalse(SetupStep.showOnStart(0, completed = true))
    }

    @Test fun iptvOnlyPathSkipsReceiverAndViewing() {
        val iptvOnly = SetupConditions(accountRequired = false, hasReceiver = false, wantReceiver = false)
        assertEquals(
            listOf(SetupStep.WELCOME, SetupStep.MODE, SetupStep.IPTV_PROVIDER, SetupStep.DONE),
            SetupFlow.steps(iptvOnly),
        )
        assertEquals(SetupStep.MODE, SetupFlow.next(SetupStep.WELCOME, iptvOnly))
        assertEquals(SetupStep.IPTV_PROVIDER, SetupFlow.next(SetupStep.MODE, iptvOnly))
        assertEquals(SetupStep.DONE, SetupFlow.next(SetupStep.IPTV_PROVIDER, iptvOnly))
        assertEquals(listOf(SetupStep.PROFILE), SetupFlow.extras(iptvOnly))
        assertFalse(SetupStep.RECEIVER in SetupFlow.steps(iptvOnly))
        assertFalse(SetupStep.VIEWING in SetupFlow.steps(iptvOnly))
        assertFalse(SetupStep.SYNC_LINK in SetupFlow.steps(SetupConditions(syncOffered = true, hasReceiver = false, wantReceiver = false)))
    }

    @Test fun choosingReceiverKeepsTheReceiverStep() {
        val chosen = SetupConditions(accountRequired = false, hasReceiver = false, wantReceiver = true)
        assertEquals(
            listOf(SetupStep.WELCOME, SetupStep.MODE, SetupStep.RECEIVER, SetupStep.IPTV_PROVIDER, SetupStep.DONE),
            SetupFlow.steps(chosen),
        )
        assertEquals(SetupStep.MODE, SetupFlow.next(SetupStep.WELCOME, chosen))
        assertEquals(SetupStep.RECEIVER, SetupFlow.next(SetupStep.MODE, chosen))
        assertEquals(SetupStep.IPTV_PROVIDER, SetupFlow.next(SetupStep.RECEIVER, chosen))
        // Once a receiver is saved, the mode question is no longer shown.
        val saved = SetupConditions(accountRequired = true, hasReceiver = true, wantReceiver = true)
        assertFalse(SetupStep.MODE in SetupFlow.steps(saved))
        assertEquals(SetupStep.RECEIVER, SetupFlow.next(SetupStep.WELCOME, saved))
    }

    @Test fun updatePromptWaitsForSetup() {
        assertFalse(SetupStep.allowsUpdatePrompt(receiverCount = 0, completed = false, onSetupScreen = true))
        assertFalse(SetupStep.allowsUpdatePrompt(receiverCount = 1, completed = false, onSetupScreen = true))
        assertFalse(SetupStep.allowsUpdatePrompt(receiverCount = 1, completed = true, onSetupScreen = true))
        assertFalse(SetupStep.allowsUpdatePrompt(receiverCount = 0, completed = false, onSetupScreen = false))
        assertTrue(SetupStep.allowsUpdatePrompt(receiverCount = 1, completed = false, onSetupScreen = false))
        assertTrue(SetupStep.allowsUpdatePrompt(receiverCount = 0, completed = true, onSetupScreen = false))
    }
}
