package com.enigmacast.domain.xtream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IptvProviderSelectionTest {
    @Test
    fun selectingOneOfTwoKeepsBothAndDisablesTheOther() {
        val flags = IptvProviderSelection.enabledBySelection(listOf("a", "b"), setOf("a"))
        assertEquals(setOf("a", "b"), flags.keys)
        assertTrue(flags.getValue("a"))
        assertFalse(flags.getValue("b"))
    }

    @Test
    fun selectingNoneLeavesEveryProviderDisabledButPresent() {
        val flags = IptvProviderSelection.enabledBySelection(listOf("a", "b"), emptySet())
        assertEquals(mapOf("a" to false, "b" to false), flags)
    }

    @Test
    fun publishAfterALocalSubsetStillKeepsUnselectedProvidersOnTheServer() {
        // The wizard used to persist only the chosen ids and POST that list, which deleted "b".
        val published = IptvProviderSelection.idsToPublish(
            localIds = listOf("a"),
            remoteIds = listOf("a", "b"),
            deletedIds = emptySet(),
        )
        assertEquals(listOf("a", "b"), published)
    }

    @Test
    fun anExplicitDeleteMayDropAProviderFromThePublishedList() {
        val published = IptvProviderSelection.idsToPublish(
            localIds = listOf("a"),
            remoteIds = listOf("a", "b"),
            deletedIds = setOf("b"),
        )
        assertEquals(listOf("a"), published)
    }

    @Test
    fun aNewLocalProviderIsPublishedAlongsideExistingRemoteOnes() {
        val published = IptvProviderSelection.idsToPublish(
            localIds = listOf("a", "c"),
            remoteIds = listOf("a", "b"),
        )
        assertEquals(listOf("a", "c", "b"), published)
    }

    @Test
    fun blankIdsAndDeletedLocalsAreIgnored() {
        val published = IptvProviderSelection.idsToPublish(
            localIds = listOf("a", "", "gone"),
            remoteIds = listOf("b", ""),
            deletedIds = setOf("gone"),
        )
        assertEquals(listOf("a", "b"), published)
    }
}
