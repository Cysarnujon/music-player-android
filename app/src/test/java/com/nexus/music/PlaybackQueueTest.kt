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
        assertEquals(0..250, queueWindowBounds(size = 251, centerIndex = 0, radius = 250))
        assertEquals(0..251, queueWindowBounds(size = 252, centerIndex = 251, radius = 250))
        assertEquals(0..499, queueWindowBounds(size = 500, centerIndex = 250, radius = 250))
        assertEquals(IntRange.EMPTY, queueWindowBounds(size = 0, centerIndex = 0, radius = 2))
    }

    @Test
    fun repeatAllWrapsShuffledLogicalQueueToItsFirstItem() {
        val selection = selectPlaybackQueue(
            sourceTracks = (1L..501L).toList(),
            selectedTrack = 251L,
            shuffle = true,
            random = Random(42)
        )

        val repeatIndex = resolveWindowedRepeatIndex(
            queueSize = selection.tracks.size,
            currentIndex = selection.tracks.lastIndex,
            repeatMode = "all"
        )

        assertEquals(250, selection.currentIndex)
        assertEquals(0, repeatIndex)
        assertEquals(selection.tracks.first(), selection.tracks[repeatIndex!!])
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
    fun moveToIndexForwardAcrossCurrentShiftsCurrentLeft() {
        val result = moveToIndexInQueue(
            queue = listOf("a", "b", "c", "d"),
            original = listOf("a", "b", "c", "d"),
            currentIndex = 1,
            fromIndex = 0,
            toIndex = 2,
            shuffle = false
        )

        assertEquals(listOf("b", "c", "a", "d"), result?.queue)
        assertEquals(listOf("b", "c", "a", "d"), result?.original)
        assertEquals(0, result?.currentIndex)
    }

    @Test
    fun moveToIndexBackwardAcrossCurrentShiftsCurrentRight() {
        val result = moveToIndexInQueue(
            queue = listOf("a", "b", "c", "d"),
            original = listOf("a", "b", "c", "d"),
            currentIndex = 2,
            fromIndex = 3,
            toIndex = 1,
            shuffle = false
        )

        assertEquals(listOf("a", "d", "b", "c"), result?.queue)
        assertEquals(3, result?.currentIndex)
    }

    @Test
    fun moveToIndexCanMoveCurrentItemItself() {
        val forward = moveToIndexInQueue(
            queue = listOf("a", "b", "c", "d"),
            original = listOf("a", "b", "c", "d"),
            currentIndex = 1,
            fromIndex = 1,
            toIndex = 3,
            shuffle = false
        )
        assertEquals(listOf("a", "c", "d", "b"), forward?.queue)
        assertEquals(3, forward?.currentIndex)

        val backward = moveToIndexInQueue(
            queue = listOf("a", "b", "c", "d"),
            original = listOf("a", "b", "c", "d"),
            currentIndex = 2,
            fromIndex = 2,
            toIndex = 0,
            shuffle = false
        )
        assertEquals(listOf("c", "a", "b", "d"), backward?.queue)
        assertEquals(0, backward?.currentIndex)
    }

    @Test
    fun moveToIndexSameIndexReturnsEqualResult() {
        val queue = listOf("a", "b", "c")
        val result = moveToIndexInQueue(queue, queue, currentIndex = 1, fromIndex = 1, toIndex = 1, shuffle = false)

        assertEquals(queue, result?.queue)
        assertEquals(queue, result?.original)
        assertEquals(1, result?.currentIndex)
    }

    @Test
    fun moveToIndexInvalidIndicesAreRejected() {
        val queue = listOf("a", "b", "c")
        assertNull(moveToIndexInQueue(queue, queue, currentIndex = 1, fromIndex = -1, toIndex = 0, shuffle = false))
        assertNull(moveToIndexInQueue(queue, queue, currentIndex = 1, fromIndex = 0, toIndex = 3, shuffle = false))
        assertNull(moveToIndexInQueue(queue, queue, currentIndex = 1, fromIndex = 3, toIndex = 0, shuffle = false))
        assertNull(moveToIndexInQueue(emptyList<String>(), emptyList<String>(), currentIndex = -1, fromIndex = 0, toIndex = 0, shuffle = false))
    }

    @Test
    fun moveToIndexWithShuffleOnLeavesOriginalUntouched() {
        val result = moveToIndexInQueue(
            queue = listOf("c", "a", "b"),
            original = listOf("a", "b", "c"),
            currentIndex = 0,
            fromIndex = 2,
            toIndex = 0,
            shuffle = true
        )

        assertEquals(listOf("b", "c", "a"), result?.queue)
        assertEquals(listOf("a", "b", "c"), result?.original)
        assertEquals(1, result?.currentIndex)
    }

    @Test
    fun moveToIndexOperatesByIndexWithDuplicates() {
        val result = moveToIndexInQueue(
            queue = listOf("a", "b", "a", "c"),
            original = listOf("a", "b", "a", "c"),
            currentIndex = 3,
            fromIndex = 2,
            toIndex = 0,
            shuffle = false
        )

        assertEquals(listOf("a", "a", "b", "c"), result?.queue)
        assertEquals(listOf("a", "a", "b", "c"), result?.original)
        assertEquals(3, result?.currentIndex)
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

    @Test
    fun manualNextInsideWindowSeeksNext() {
        assertEquals(
            ManualNextAction.SeekNextInWindow,
            resolveManualNext(queueSize = 1_000, currentIndex = 100, windowStart = 0, windowCount = 351, repeatMode = "off")
        )
        assertEquals(
            ManualNextAction.SeekNextInWindow,
            resolveManualNext(queueSize = 1_000, currentIndex = 100, windowStart = 50, windowCount = 200, repeatMode = "off")
        )
    }

    @Test
    fun manualNextAtWindowEdgeLoadsNextLogicalIndex() {
        assertEquals(
            ManualNextAction.LoadIndex(350),
            resolveManualNext(queueSize = 1_000, currentIndex = 349, windowStart = 0, windowCount = 350, repeatMode = "off")
        )
        // Repeat-all at a window edge (not queue end) still loads +1, not 0.
        assertEquals(
            ManualNextAction.LoadIndex(350),
            resolveManualNext(queueSize = 1_000, currentIndex = 349, windowStart = 0, windowCount = 350, repeatMode = "all")
        )
    }

    @Test
    fun manualNextAtEndRepeatAllDependsOnQueueSize() {
        assertEquals(
            ManualNextAction.SeekToZero,
            resolveManualNext(queueSize = 500, currentIndex = 499, windowStart = 0, windowCount = 500, repeatMode = "all")
        )
        assertEquals(
            ManualNextAction.LoadIndex(0),
            resolveManualNext(queueSize = 501, currentIndex = 500, windowStart = 250, windowCount = 251, repeatMode = "all")
        )
        assertEquals(
            ManualNextAction.LoadIndex(0),
            resolveManualNext(queueSize = 502, currentIndex = 501, windowStart = 251, windowCount = 251, repeatMode = "all")
        )
        assertEquals(
            ManualNextAction.LoadIndex(0),
            resolveManualNext(queueSize = 1_000, currentIndex = 999, windowStart = 749, windowCount = 251, repeatMode = "all")
        )
    }

    @Test
    fun manualNextAtEndWithOffOneOrUnknownRepeatIsNoOp() {
        assertEquals(
            ManualNextAction.NoOp,
            resolveManualNext(queueSize = 10, currentIndex = 9, windowStart = 0, windowCount = 10, repeatMode = "off")
        )
        assertEquals(
            ManualNextAction.NoOp,
            resolveManualNext(queueSize = 10, currentIndex = 9, windowStart = 0, windowCount = 10, repeatMode = "one")
        )
        assertEquals(
            ManualNextAction.NoOp,
            resolveManualNext(queueSize = 10, currentIndex = 9, windowStart = 0, windowCount = 10, repeatMode = "xyz")
        )
    }

    @Test
    fun windowedRepeatAllAtLogicalEndReloadsIndexZero() {
        assertEquals(0..250, queueWindowBounds(size = 501, centerIndex = 0, radius = 250))
        assertEquals(250..500, queueWindowBounds(size = 501, centerIndex = 500, radius = 250))
        assertEquals(0..250, queueWindowBounds(size = 502, centerIndex = 0, radius = 250))
        assertEquals(251..501, queueWindowBounds(size = 502, centerIndex = 501, radius = 250))
        assertEquals(749..999, queueWindowBounds(size = 1_000, centerIndex = 999, radius = 250))
        assertEquals(11_749..11_999, queueWindowBounds(size = 12_000, centerIndex = 11_999, radius = 250))
        assertEquals(0, resolveWindowedRepeatIndex(queueSize = 501, currentIndex = 500, repeatMode = "all"))
        assertEquals(0, resolveWindowedRepeatIndex(queueSize = 502, currentIndex = 501, repeatMode = "all"))
        assertEquals(0, resolveWindowedRepeatIndex(queueSize = 1_000, currentIndex = 999, repeatMode = "all"))
        assertEquals(0, resolveWindowedRepeatIndex(queueSize = 12_000, currentIndex = 11_999, repeatMode = "all"))
        assertNull(resolveWindowedRepeatIndex(queueSize = 500, currentIndex = 499, repeatMode = "all"))
        assertNull(resolveWindowedRepeatIndex(queueSize = 501, currentIndex = 499, repeatMode = "all"))
        assertNull(resolveWindowedRepeatIndex(queueSize = 1_000, currentIndex = 998, repeatMode = "all"))
        assertNull(resolveWindowedRepeatIndex(queueSize = 1_000, currentIndex = 999, repeatMode = "off"))
        assertNull(resolveWindowedRepeatIndex(queueSize = 1_000, currentIndex = 999, repeatMode = "one"))
    }

    @Test
    fun manualNextRepeatOneOutsideEndStillAdvances() {
        assertEquals(
            ManualNextAction.SeekNextInWindow,
            resolveManualNext(queueSize = 100, currentIndex = 50, windowStart = 0, windowCount = 100, repeatMode = "one")
        )
    }

    @Test
    fun manualNextEmptyQueueOrInvalidCurrentIsNoOp() {
        assertEquals(
            ManualNextAction.NoOp,
            resolveManualNext(queueSize = 0, currentIndex = 0, windowStart = 0, windowCount = 0, repeatMode = "all")
        )
        assertEquals(
            ManualNextAction.NoOp,
            resolveManualNext(queueSize = 100, currentIndex = -1, windowStart = 0, windowCount = 100, repeatMode = "all")
        )
        assertEquals(
            ManualNextAction.NoOp,
            resolveManualNext(queueSize = 100, currentIndex = 100, windowStart = 0, windowCount = 100, repeatMode = "all")
        )
    }

    @Test
    fun manualNextDisplacedWindowIsNoOp() {
        assertEquals(
            ManualNextAction.NoOp,
            resolveManualNext(queueSize = 1_000, currentIndex = 100, windowStart = 900, windowCount = 100, repeatMode = "all")
        )
    }

    @Test
    fun manualNextClampsWindowStartAndCount() {
        assertEquals(
            ManualNextAction.SeekNextInWindow,
            resolveManualNext(queueSize = 100, currentIndex = 10, windowStart = -50, windowCount = 99_999, repeatMode = "off")
        )
        assertEquals(
            ManualNextAction.NoOp,
            resolveManualNext(queueSize = 100, currentIndex = 10, windowStart = 0, windowCount = -5, repeatMode = "off")
        )
    }
}
