package com.enigmacast.domain.gdrive

enum class SyncSource { RECEIVER, GOOGLE_DRIVE }

enum class SyncSourceAction { NONE, LINK_DRIVE, ACTIVATE_DRIVE, RETURN_TO_RECEIVER }

enum class SyncSourceEvent {
    DRIVE_ACTIVATED,
    RETURNED_TO_RECEIVER,
    RETURN_FAILED,
    SIGNED_OUT,
}

object SyncSourceMachine {
    fun resolve(stored: String?, driveLinked: Boolean, migrationDone: Boolean): SyncSource =
        SyncSource.values().firstOrNull { it.name == stored }
            ?: if (driveLinked && migrationDone) SyncSource.GOOGLE_DRIVE else SyncSource.RECEIVER

    fun select(
        current: SyncSource,
        target: SyncSource,
        driveLinked: Boolean,
        busy: Boolean = false,
    ): SyncSourceAction {
        if (busy || current == target) return SyncSourceAction.NONE
        return when (target) {
            SyncSource.RECEIVER -> SyncSourceAction.RETURN_TO_RECEIVER
            SyncSource.GOOGLE_DRIVE ->
                if (driveLinked) SyncSourceAction.ACTIVATE_DRIVE else SyncSourceAction.LINK_DRIVE
        }
    }

    fun next(current: SyncSource, event: SyncSourceEvent): SyncSource = when (event) {
        SyncSourceEvent.DRIVE_ACTIVATED -> SyncSource.GOOGLE_DRIVE
        SyncSourceEvent.RETURNED_TO_RECEIVER -> SyncSource.RECEIVER
        SyncSourceEvent.RETURN_FAILED -> current
        SyncSourceEvent.SIGNED_OUT -> SyncSource.RECEIVER
    }

    fun allows(active: SyncSource, source: SyncSource): Boolean = active == source
}
