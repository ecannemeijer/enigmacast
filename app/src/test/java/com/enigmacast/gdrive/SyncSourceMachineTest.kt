package com.enigmacast.gdrive

import com.enigmacast.domain.gdrive.*
import org.junit.Assert.*
import org.junit.Test

class SyncSourceMachineTest {
    private val receiver = SyncSource.RECEIVER
    private val drive = SyncSource.GOOGLE_DRIVE

    @Test fun upgradeUsesDriveOnlyWhenLinkedAndMigrationDone() {
        assertEquals(drive, SyncSourceMachine.resolve(null, driveLinked = true, migrationDone = true))
        assertEquals(receiver, SyncSourceMachine.resolve(null, driveLinked = true, migrationDone = false))
        assertEquals(receiver, SyncSourceMachine.resolve(null, driveLinked = false, migrationDone = true))
        assertEquals(receiver, SyncSourceMachine.resolve(null, driveLinked = false, migrationDone = false))
    }

    @Test fun savedChoiceOverridesUpgradeDefault() {
        // After switching back, saved Google tokens must not reactivate Drive.
        assertEquals(receiver, SyncSourceMachine.resolve("RECEIVER", driveLinked = true, migrationDone = true))
        assertEquals(drive, SyncSourceMachine.resolve("GOOGLE_DRIVE", driveLinked = true, migrationDone = false))
        assertEquals(drive, SyncSourceMachine.resolve("GOOGLE_DRIVE", driveLinked = false, migrationDone = false))
        assertEquals(receiver, SyncSourceMachine.resolve("unknown", driveLinked = false, migrationDone = false))
    }

    @Test fun selectingDriveLinksOnlyWhenNoSavedAccountExists() {
        assertEquals(SyncSourceAction.LINK_DRIVE, SyncSourceMachine.select(receiver, drive, driveLinked = false))
        assertEquals(SyncSourceAction.ACTIVATE_DRIVE, SyncSourceMachine.select(receiver, drive, driveLinked = true))
        assertEquals(SyncSourceAction.RETURN_TO_RECEIVER, SyncSourceMachine.select(drive, receiver, driveLinked = true))
        assertEquals(SyncSourceAction.RETURN_TO_RECEIVER, SyncSourceMachine.select(drive, receiver, driveLinked = false))
    }

    @Test fun sameSelectionAndConcurrentSwitchDoNothing() {
        for (source in SyncSource.values()) {
            assertEquals(SyncSourceAction.NONE, SyncSourceMachine.select(source, source, driveLinked = true))
        }
        assertEquals(SyncSourceAction.NONE, SyncSourceMachine.select(receiver, drive, driveLinked = true, busy = true))
        assertEquals(SyncSourceAction.NONE, SyncSourceMachine.select(drive, receiver, driveLinked = true, busy = true))
    }

    @Test fun switchingRoundTripKeepsExactlyOneActiveSource() {
        var source = SyncSourceMachine.resolve(null, driveLinked = true, migrationDone = true)
        source = SyncSourceMachine.next(source, SyncSourceEvent.RETURN_FAILED)
        assertEquals(drive, source)
        source = SyncSourceMachine.next(source, SyncSourceEvent.RETURNED_TO_RECEIVER)
        assertEquals(receiver, source)
        assertEquals(SyncSourceAction.ACTIVATE_DRIVE, SyncSourceMachine.select(source, drive, driveLinked = true))
        source = SyncSourceMachine.next(source, SyncSourceEvent.DRIVE_ACTIVATED)
        assertEquals(drive, source)
        for (active in SyncSource.values()) {
            assertEquals(1, SyncSource.values().count { SyncSourceMachine.allows(active, it) })
        }
        assertTrue(SyncSourceMachine.allows(source, drive))
        assertFalse(SyncSourceMachine.allows(source, receiver))
    }

    @Test fun signingOutReturnsToReceiverAndRequiresQrLogin() {
        for (start in SyncSource.values()) {
            val source = SyncSourceMachine.next(start, SyncSourceEvent.SIGNED_OUT)
            assertEquals(receiver, source)
            assertEquals(SyncSourceAction.LINK_DRIVE, SyncSourceMachine.select(source, drive, driveLinked = false))
        }
    }
}
