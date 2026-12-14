package com.nexus.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeMixesTest {

    private fun allocate(candidates: List<List<Long>>, maxPerMix: Int = 30): List<List<Long>> =
        allocateMixTracks(candidates, trackId = { it }, maxPerMix = maxPerMix)

    @Test
    fun noTrackRepeatsAcrossMixes() {
        // Same songs belong to the artist, album, genre and decade groups.
        val result = allocate(
            listOf(
                listOf(1L, 2L, 3L),
                listOf(3L, 4L, 5L),
                listOf(5L, 6L, 1L)
            )
        )

        val all = result.flatten()
        assertEquals(all.size, all.distinct().size)
        assertEquals(setOf(1L, 2L, 3L, 4L, 5L, 6L), all.toSet())
    }

    @Test
    fun roundRobinIsFairToContestedTracks() {
        val result = allocate(
            listOf(
                listOf(1L, 2L, 3L, 4L),
                listOf(1L, 2L, 3L, 5L)
            ),
            maxPerMix = 3
        )

        // Round 1: A gets 1, B gets 2 (1 taken). Round 2: A gets 3, B gets 5.
        // Round 3: A gets 4, B exhausted. Neither mix starves.
        assertEquals(listOf(1L, 3L, 4L), result[0])
        assertEquals(listOf(2L, 5L), result[1])
    }

    @Test
    fun duplicatesInsideOneSourceAreSkipped() {
        val result = allocate(listOf(listOf(7L, 7L, 8L, 7L, 9L)))

        assertEquals(listOf(7L, 8L, 9L), result.single())
    }

    @Test
    fun maxPerMixIsRespectedAndSourceOrderPreserved() {
        val result = allocate(
            listOf(
                listOf(10L, 20L, 30L, 40L, 50L),
                listOf(60L, 70L)
            ),
            maxPerMix = 2
        )

        assertEquals(listOf(10L, 20L), result[0])
        assertEquals(listOf(60L, 70L), result[1])
    }

    @Test
    fun emptySourcesStayAlignedAndEmpty() {
        val result = allocate(listOf(emptyList(), listOf(1L), emptyList()))

        assertEquals(3, result.size)
        assertTrue(result[0].isEmpty())
        assertEquals(listOf(1L), result[1])
        assertTrue(result[2].isEmpty())
    }
}
