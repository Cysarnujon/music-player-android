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
