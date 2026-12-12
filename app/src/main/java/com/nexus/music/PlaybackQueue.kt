package com.nexus.music

import kotlin.random.Random

internal data class PlaybackQueueSelection<T>(
    val originalTracks: List<T>,
    val tracks: List<T>,
    val currentIndex: Int
)

/**
 * Creates a queue from the collection the user is currently viewing.
 * If the selected item is not in that collection, it is placed first rather
 * than silently switching to an unrelated global library queue.
 */
internal fun <T> selectPlaybackQueue(
    sourceTracks: List<T>,
    selectedTrack: T,
    shuffle: Boolean,
    random: Random = Random.Default
): PlaybackQueueSelection<T> {
    val originalTracks = if (sourceTracks.any { it == selectedTrack }) {
        sourceTracks.toList()
    } else {
        listOf(selectedTrack) + sourceTracks
    }
    val currentIndex = originalTracks.indexOf(selectedTrack)
    val orderedTracks = if (shuffle) {
        originalTracks.take(currentIndex + 1) +
            originalTracks.drop(currentIndex + 1).shuffled(random)
    } else {
        originalTracks
    }
    return PlaybackQueueSelection(
        originalTracks = originalTracks,
        tracks = orderedTracks,
        currentIndex = currentIndex
    )
}

/**
 * Bounds of the slice of the queue sent to the player around [centerIndex].
 * Materialising the whole library as Media3 MediaItems (up to ~12k tracks)
 * on every tap was a visible freeze; only this window is loaded into the
 * player and it slides as playback approaches its edges.
 */
internal fun queueWindowBounds(size: Int, centerIndex: Int, radius: Int): IntRange {
    if (size <= 0) return IntRange.EMPTY
    val safeCenter = centerIndex.coerceIn(0, size - 1)
    val start = (safeCenter - radius).coerceAtLeast(0)
    val endInclusive = (safeCenter + radius).coerceAtMost(size - 1)
    return start..endInclusive
}
