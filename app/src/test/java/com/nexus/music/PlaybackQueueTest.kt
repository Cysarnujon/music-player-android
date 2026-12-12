package com.nexus.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class PlaybackQueueTest {
    @Test
    fun selectedTrackStartsAtItsPositionInTheCurrentCollection() {
        val source = listOf("a", "b", "c", "d")

        val result = selectPlaybackQueue(source, "c", shuffle = false)

        assertEquals(source, result.originalTracks)
        assertEquals(source, result.tracks)
        assertEquals(2, result.currentIndex)
    }

    @Test
    fun shuffleKeepsTracksUpToTheSelectedTrackInPlace() {
        val source = listOf("a", "b", "c", "d", "e")

        val result = selectPlaybackQueue(source, "c", shuffle = true, random = Random(42))

        assertEquals(listOf("a", "b", "c"), result.tracks.take(3))
        assertEquals(2, result.currentIndex)
        assertEquals(source.toSet(), result.tracks.toSet())
        assertEquals(source.size, result.tracks.size)
    }

    @Test
    fun selectedTrackMissingFromSourceIsAddedAtTheBeginning() {
        val result = selectPlaybackQueue(listOf("a", "b"), "x", shuffle = false)

        assertEquals(listOf("x", "a", "b"), result.originalTracks)
        assertEquals(0, result.currentIndex)
    }

    @Test
    fun emptySourceStillProducesAPlayableQueue() {
        val result = selectPlaybackQueue(emptyList<String>(), "only", shuffle = true)

        assertEquals(listOf("only"), result.tracks)
        assertEquals(0, result.currentIndex)
        assertTrue(result.tracks.isNotEmpty())
    }

    @Test
    fun windowCentersOnCurrentIndex() {
        assertEquals(8..12, queueWindowBounds(size = 100, centerIndex = 10, radius = 2))
    }

    @Test
    fun windowClampsToListStartAndEnd() {
        assertEquals(0..2, queueWindowBounds(size = 100, centerIndex = 0, radius = 2))
        assertEquals(97..99, queueWindowBounds(size = 100, centerIndex = 99, radius = 2))
    }

    @Test
    fun windowCoversWholeSmallQueueAndEmptyQueue() {
        assertEquals(0..2, queueWindowBounds(size = 3, centerIndex = 1, radius = 250))
        assertEquals(IntRange.EMPTY, queueWindowBounds(size = 0, centerIndex = 0, radius = 2))
    }
}
