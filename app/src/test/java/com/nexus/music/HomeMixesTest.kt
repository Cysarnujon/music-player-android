package com.nexus.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeMixesTest {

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
}
