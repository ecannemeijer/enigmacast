package com.enigmacast.domain.xtream

/**
 * How a TV chooses which IPTV providers to use, without changing what is stored on the
 * Enigma2 receiver / sync server.
 *
 * Selecting a provider in the wizard or settings is a local (this TV) choice. Unselected
 * providers must stay on the receiver. Only an explicit delete may remove one there.
 */
object IptvProviderSelection {
    /** Every known provider stays listed; only [selectedIds] are used on this TV. */
    fun enabledBySelection(availableIds: Collection<String>, selectedIds: Set<String>): Map<String, Boolean> =
        availableIds.associateWith { it in selectedIds }

    /**
     * Provider ids that may be written to the sync server.
     * [localIds] is what this TV has; [remoteIds] is already on the server.
     * Only [deletedIds] may disappear from the published list — deselect is not a delete.
     */
    fun idsToPublish(
        localIds: Collection<String>,
        remoteIds: Collection<String>,
        deletedIds: Set<String> = emptySet(),
    ): List<String> {
        val local = localIds.filter { it.isNotBlank() && it !in deletedIds }
        val keepRemote = remoteIds.filter { it.isNotBlank() && it !in deletedIds && it !in local }
        return local + keepRemote
    }
}
