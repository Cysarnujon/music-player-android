package com.nexus.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeMixesTest {

    private data class CreditedTrack(val id: Long, val credits: List<String>)

    private fun distinct(tracks: List<Long>): List<Long> =
        distinctTracksById(tracks) { it }

    @Test
    fun duplicatesInsideOneMixAreRemovedKeepingFirstOccurrenceOrder() {
        assertEquals(
            listOf(7L, 8L, 9L),
            distinct(listOf(7L, 8L, 7L, 9L, 8L))
        )
    }

    @Test
    fun uniqueTracksArePreservedAsIs() {
        assertEquals(listOf(1L, 2L, 3L), distinct(listOf(1L, 2L, 3L)))
    }

    @Test
    fun emptySourceStaysEmpty() {
        assertTrue(distinct(emptyList()).isEmpty())
    }

    @Test
    fun allDuplicatesCollapseToOne() {
        assertEquals(listOf(5L), distinct(listOf(5L, 5L, 5L)))
    }

    @Test
    fun artistMixMergesAccentedVariantsIntoCompleteOrderedCanonicalCollection() {
        val source = listOf(
            CreditedTrack(1L, listOf("José", "JOSE", "B")),
            CreditedTrack(2L, listOf("JOSE")),
            CreditedTrack(3L, listOf("Jose")),
            CreditedTrack(4L, listOf("B", "JOSÉ")),
            CreditedTrack(1L, listOf("Jose"))
        )

        val groups = groupHomeArtistTracks(
            tracks = source,
            canonicalArtistCounts = listOf("Jose" to 3, "José" to 10)
        ) { it.credits }
        val joseGroup = groups.single { it.artistName == "José" }
        val bGroup = groups.single { it.artistName == "B" }
        val joseMixTracks = distinctTracksById(joseGroup.tracks) { it.id }
        val playbackRequest = homeMixPlaybackRequest(joseMixTracks)

        assertEquals(listOf(1L, 2L, 3L, 4L, 1L), joseGroup.tracks.map { it.id })
        assertEquals(listOf(1L, 4L), bGroup.tracks.map { it.id })
        assertEquals(listOf(1L, 2L, 3L, 4L), joseMixTracks.map { it.id })
        assertEquals(1L, playbackRequest?.selectedTrack?.id)
        assertEquals(listOf(1L, 2L, 3L, 4L), playbackRequest?.sourceTracks?.map { it.id })
    }
}
