package com.nexus.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

    @Test
    fun snapshotCodecRoundTripWithoutShuffleOmitsOriginalOrder() {
        val snapshot = PlaybackQueueSnapshot(
            queueIds = listOf(10L, 20L, 30L),
            currentId = 20L,
            queueIndex = 1,
            shuffle = false,
            repeat = "all",
            positionMs = 1_234L
        )

        val encoded = PlaybackSnapshotCodec.encode(snapshot)

        assertEquals("v=1;q=10,20,30;cur=20;idx=1;shuf=0;rep=all;pos=1234", encoded)
        assertEquals(snapshot, PlaybackSnapshotCodec.decode(encoded))
    }

    @Test
    fun snapshotCodecRoundTripWithShufflePreservesOriginalOrder() {
        val snapshot = PlaybackQueueSnapshot(
            queueIds = listOf(30L, 10L, 20L),
            originalIds = listOf(10L, 20L, 30L),
            currentId = 10L,
            queueIndex = 1,
            shuffle = true,
            repeat = "one",
            positionMs = 500L
        )

        val decoded = PlaybackSnapshotCodec.decode(PlaybackSnapshotCodec.encode(snapshot))

        assertEquals(snapshot, decoded)
    }

    @Test
    fun snapshotDecodeRejectsGarbageEmptyAndWrongVersion() {
        assertNull(PlaybackSnapshotCodec.decode(null))
        assertNull(PlaybackSnapshotCodec.decode(""))
        assertNull(PlaybackSnapshotCodec.decode("   "))
        assertNull(PlaybackSnapshotCodec.decode("lixo qualquer"))
        assertNull(PlaybackSnapshotCodec.decode("v=2;q=1;cur=1;idx=0;shuf=0;rep=off;pos=0"))
        assertNull(PlaybackSnapshotCodec.decode("v=1;q=1,abc;cur=1;idx=0;shuf=0;rep=off;pos=0"))
        assertNull(PlaybackSnapshotCodec.decode("v=1;q=1;idx=0;shuf=0;rep=off;pos=0"))
        assertNull(PlaybackSnapshotCodec.decode("v=1;q=1;cur=;idx=0;shuf=0;rep=off;pos=0"))
        assertNull(PlaybackSnapshotCodec.decode("v=1;q=1;cur=-1;idx=0;shuf=0;rep=off;pos=0"))
        assertNull(PlaybackSnapshotCodec.decode("v=1;q=1;cur=1;idx=0;shuf=2;rep=off;pos=0"))
        assertNull(PlaybackSnapshotCodec.decode("v=1;q=1;cur=1;idx=0;shuf=0;rep=xyz;pos=0"))
        val tooMany = (1L..50_001L).joinToString(",")
        assertNull(PlaybackSnapshotCodec.decode("v=1;q=$tooMany;cur=1;idx=0;shuf=0;rep=off;pos=0"))
    }

    @Test
    fun snapshotDecodeAcceptsEmptyQueue() {
        val decoded = PlaybackSnapshotCodec.decode("v=1;q=;cur=;idx=-1;shuf=0;rep=off;pos=0")

        assertEquals(PlaybackQueueSnapshot(emptyList()), decoded)
    }

    @Test
    fun rebuildKeepsSurvivorsRecalculatesIndexAndClampsPosition() {
        val snapshot = PlaybackQueueSnapshot(
            queueIds = listOf(1L, 2L, 3L, 4L),
            currentId = 3L,
            queueIndex = 99,
            repeat = "all",
            positionMs = 999_999L
        )

        val rebuilt = snapshot.rebuiltWithAvailable(
            availableIds = setOf(1L, 3L, 4L),
            durationsMs = mapOf(3L to 10_000L)
        )

        assertEquals(listOf(1L, 3L, 4L), rebuilt.queueIds)
        assertEquals(3L, rebuilt.currentId)
        assertEquals(1, rebuilt.queueIndex)
        assertEquals(10_000L, rebuilt.positionMs)
        assertEquals("all", rebuilt.repeat)
    }

    @Test
    fun rebuildPicksNextSurvivorWhenCurrentTrackIsGone() {
        val snapshot = PlaybackQueueSnapshot(
            queueIds = listOf(1L, 2L, 3L, 4L),
            currentId = 2L,
            queueIndex = 1,
            positionMs = 5_000L
        )

        val rebuilt = snapshot.rebuiltWithAvailable(setOf(1L, 3L, 4L))

        assertEquals(3L, rebuilt.currentId)
        assertEquals(1, rebuilt.queueIndex)
        assertEquals(0L, rebuilt.positionMs)
    }

    @Test
    fun rebuildPicksPreviousSurvivorWhenCurrentIsLastAndGone() {
        val snapshot = PlaybackQueueSnapshot(
            queueIds = listOf(1L, 2L, 3L),
            currentId = 3L,
            queueIndex = 2,
            positionMs = 5_000L
        )

        val rebuilt = snapshot.rebuiltWithAvailable(setOf(1L, 2L))

        assertEquals(2L, rebuilt.currentId)
        assertEquals(1, rebuilt.queueIndex)
        assertEquals(0L, rebuilt.positionMs)
    }

    @Test
    fun rebuildReturnsEmptyWhenNoTrackSurvives() {
        val snapshot = PlaybackQueueSnapshot(
            queueIds = listOf(1L, 2L),
            currentId = 1L,
            queueIndex = 0,
            positionMs = 5_000L
        )

        val rebuilt = snapshot.rebuiltWithAvailable(emptySet())

        assertTrue(rebuilt.isEmpty)
        assertEquals(null, rebuilt.currentId)
        assertEquals(-1, rebuilt.queueIndex)
        assertEquals(0L, rebuilt.positionMs)
    }

    @Test
    fun rebuildPreservesQueueLargerThanWindow() {
        val ids = (1L..1_000L).toList()
        val snapshot = PlaybackQueueSnapshot(
            queueIds = ids,
            currentId = 777L,
            queueIndex = 776,
            positionMs = 60_000L
        )

        val rebuilt = snapshot.rebuiltWithAvailable(ids.toSet(), mapOf(777L to 120_000L))

        assertEquals(ids, rebuilt.queueIds)
        assertEquals(777L, rebuilt.currentId)
        assertEquals(776, rebuilt.queueIndex)
        assertEquals(60_000L, rebuilt.positionMs)
    }

    @Test
    fun rebuildWithShufflePreservesOriginalOrderForUnshuffle() {
        val snapshot = PlaybackQueueSnapshot(
            queueIds = listOf(3L, 1L, 2L),
            originalIds = listOf(1L, 2L, 3L),
            currentId = 1L,
            queueIndex = 1,
            shuffle = true
        )

        val rebuilt = snapshot.rebuiltWithAvailable(setOf(1L, 2L, 3L))

        assertEquals(listOf(3L, 1L, 2L), rebuilt.queueIds)
        assertEquals(listOf(1L, 2L, 3L), rebuilt.originalIds)
        assertTrue(rebuilt.shuffle)
    }

    @Test
    fun removeBeforeCurrentShiftsIndexAndSyncsOriginal() {
        val result = removeFromQueue(
            queue = listOf("a", "b", "c", "d"),
            original = listOf("a", "b", "c", "d"),
            currentIndex = 2,
            removeIndex = 0
        )

        assertEquals(listOf("b", "c", "d"), result?.queue)
        assertEquals(listOf("b", "c", "d"), result?.original)
        assertEquals(1, result?.currentIndex)
    }

    @Test
    fun removeAfterCurrentKeepsIndex() {
        val result = removeFromQueue(
            queue = listOf("a", "b", "c", "d"),
            original = listOf("a", "b", "c", "d"),
            currentIndex = 2,
            removeIndex = 3
        )

        assertEquals(listOf("a", "b", "c"), result?.queue)
        assertEquals(2, result?.currentIndex)
    }

    @Test
    fun removeCurrentOrInvalidIndexIsRejected() {
        val queue = listOf("a", "b", "c")
        assertNull(removeFromQueue(queue, queue, currentIndex = 1, removeIndex = 1))
        assertNull(removeFromQueue(queue, queue, currentIndex = 1, removeIndex = -1))
        assertNull(removeFromQueue(queue, queue, currentIndex = 1, removeIndex = 3))
    }

    @Test
    fun moveDownAcrossCurrentShiftsCurrentIndexLeft() {
        val result = moveInQueue(
            queue = listOf("a", "b", "c", "d"),
            original = listOf("a", "b", "c", "d"),
            currentIndex = 1,
            fromIndex = 0,
            delta = 1,
            shuffle = false
        )

        assertEquals(listOf("b", "a", "c", "d"), result?.queue)
        assertEquals(listOf("b", "a", "c", "d"), result?.original)
        assertEquals(0, result?.currentIndex)
    }

    @Test
    fun moveUpAcrossCurrentShiftsCurrentIndexRight() {
        val result = moveInQueue(
            queue = listOf("a", "b", "c", "d"),
            original = listOf("a", "b", "c", "d"),
            currentIndex = 2,
            fromIndex = 3,
            delta = -1,
            shuffle = false
        )

        assertEquals(listOf("a", "b", "d", "c"), result?.queue)
        assertEquals(3, result?.currentIndex)
    }

    @Test
    fun moveWithShuffleOnLeavesOriginalUntouched() {
        val result = moveInQueue(
            queue = listOf("c", "a", "b"),
            original = listOf("a", "b", "c"),
            currentIndex = 0,
            fromIndex = 2,
            delta = -1,
            shuffle = true
        )

        assertEquals(listOf("c", "b", "a"), result?.queue)
        assertEquals(listOf("a", "b", "c"), result?.original)
        assertEquals(0, result?.currentIndex)
    }

    @Test
    fun moveCurrentLimitsAndInvalidDeltaAreRejected() {
        val queue = listOf("a", "b", "c")
        assertNull(moveInQueue(queue, queue, currentIndex = 1, fromIndex = 1, delta = 1, shuffle = false))
        assertNull(moveInQueue(queue, queue, currentIndex = 1, fromIndex = 0, delta = -1, shuffle = false))
        assertNull(moveInQueue(queue, queue, currentIndex = 1, fromIndex = 2, delta = 1, shuffle = false))
        assertNull(moveInQueue(queue, queue, currentIndex = 1, fromIndex = 0, delta = 2, shuffle = false))
        assertNull(moveInQueue(queue, queue, currentIndex = 1, fromIndex = 9, delta = 1, shuffle = false))
    }

    @Test
    fun clearQueueKeepingCurrentKeepsOnlyCurrentInBothOrders() {
        val result = clearQueueKeepingCurrent(
            queue = listOf("a", "b", "c", "d"),
            original = listOf("a", "b", "c", "d"),
            currentIndex = 1
        )

        assertEquals(listOf("b"), result.queue)
        assertEquals(listOf("b"), result.original)
        assertEquals(0, result.currentIndex)
    }

    @Test
    fun clearQueueKeepingCurrentWithoutCurrentIsSafeEmpty() {
        val noCurrent = clearQueueKeepingCurrent(listOf("a", "b"), listOf("a", "b"), currentIndex = -1)
        val outOfRange = clearQueueKeepingCurrent(listOf("a", "b"), listOf("a", "b"), currentIndex = 99)

        assertTrue(noCurrent.queue.isEmpty() && noCurrent.original.isEmpty() && noCurrent.currentIndex == -1)
        assertTrue(outOfRange.queue.isEmpty() && outOfRange.currentIndex == -1)
    }

    @Test
    fun removeAndMoveOperateByIndexWithDuplicates() {
        val removed = removeFromQueue(
            queue = listOf("a", "b", "a", "c"),
            original = listOf("a", "b", "a", "c"),
            currentIndex = 3,
            removeIndex = 0
        )
        assertEquals(listOf("b", "a", "c"), removed?.queue)
        assertEquals(2, removed?.currentIndex)

        val moved = moveInQueue(
            queue = listOf("a", "b", "a"),
            original = listOf("a", "b", "a"),
            currentIndex = 1,
            fromIndex = 2,
            delta = -1,
            shuffle = false
        )
        assertEquals(listOf("a", "a", "b"), moved?.queue)
        assertEquals(2, moved?.currentIndex)
    }

    @Test
    fun rebuildIgnoresDuplicatesAndNegativeIds() {
        val snapshot = PlaybackQueueSnapshot(
            queueIds = listOf(1L, -5L, 2L, 2L, 3L, -1L),
            currentId = 2L,
            queueIndex = 4,
            positionMs = -50L
        )

        val rebuilt = snapshot.rebuiltWithAvailable(setOf(1L, 2L, 3L))

        assertEquals(listOf(1L, 2L, 3L), rebuilt.queueIds)
        assertEquals(2L, rebuilt.currentId)
        assertEquals(1, rebuilt.queueIndex)
        assertEquals(0L, rebuilt.positionMs)
    }
}
