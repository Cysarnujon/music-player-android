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

/**
 * Pure snapshot of the playback queue (ids only), in the v1 string format:
 * `v=1;q=<effective order ids>;o=<original order ids, omitted when shuf=0>;`
 * `cur=<current id>;idx=<queueIndex>;shuf=<0/1>;rep=<off|all|one>;pos=<ms>`.
 * No Android types here: persistence lives in PlaybackStateStore.
 */
internal data class PlaybackQueueSnapshot(
    val queueIds: List<Long>,
    val originalIds: List<Long>? = null,
    val currentId: Long? = null,
    val queueIndex: Int = -1,
    val shuffle: Boolean = false,
    val repeat: String = "off",
    val positionMs: Long = 0L
) {
    val isEmpty: Boolean get() = queueIds.isEmpty()
}

internal object PlaybackSnapshotCodec {
    private const val MAX_IDS = 50_000
    private val repeatModes = setOf("off", "all", "one")

    fun encode(snapshot: PlaybackQueueSnapshot): String {
        val parts = mutableListOf(
            "v=1",
            "q=${snapshot.queueIds.joinToString(",")}"
        )
        if (snapshot.shuffle) {
            parts += "o=${(snapshot.originalIds ?: snapshot.queueIds).joinToString(",")}"
        }
        parts += "cur=${snapshot.currentId?.toString() ?: ""}"
        parts += "idx=${snapshot.queueIndex}"
        parts += "shuf=${if (snapshot.shuffle) 1 else 0}"
        parts += "rep=${snapshot.repeat.takeIf { it in repeatModes } ?: "off"}"
        parts += "pos=${snapshot.positionMs.coerceAtLeast(0L)}"
        return parts.joinToString(";")
    }

    fun decode(raw: String?): PlaybackQueueSnapshot? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val fields = raw.split(";").mapNotNull { part ->
                val eq = part.indexOf('=').takeIf { it > 0 } ?: return@mapNotNull null
                part.substring(0, eq) to part.substring(eq + 1)
            }.toMap()
            require(fields["v"] == "1")
            val queueIds = parseIds(requireNotNull(fields["q"]))
            val originalIds = fields["o"]?.let { parseIds(it) }
            val curRaw = requireNotNull(fields["cur"])
            val currentId: Long? = if (curRaw.isEmpty()) {
                null
            } else {
                curRaw.toLong().also { require(it >= 0L) }
            }
            require(queueIds.isEmpty() == (currentId == null))
            val shuffle = when (requireNotNull(fields["shuf"])) {
                "0" -> false
                "1" -> true
                else -> error("invalid shuf")
            }
            val repeat = requireNotNull(fields["rep"]).takeIf { it in repeatModes }
                ?: error("invalid rep")
            PlaybackQueueSnapshot(
                queueIds = queueIds,
                originalIds = originalIds,
                currentId = currentId,
                queueIndex = requireNotNull(fields["idx"]).toInt(),
                shuffle = shuffle,
                repeat = repeat,
                positionMs = requireNotNull(fields["pos"]).toLong().coerceAtLeast(0L)
            )
        }.getOrNull()
    }

    private fun parseIds(raw: String): List<Long> {
        if (raw.isEmpty()) return emptyList()
        val ids = raw.split(",").map { it.toLong() }
        require(ids.size <= MAX_IDS)
        return ids
    }
}

/**
 * Rebuilds a snapshot against the ids still available (e.g. tracks that still
 * exist in the library). Duplicate/negative ids are dropped keeping first
 * occurrence; when the current track is gone the next survivor in the saved
 * effective order wins, else the previous one, else an empty snapshot. The
 * index is always recalculated and the position is reset when the track
 * changes, otherwise clamped to the supplied duration when known.
 */
internal fun PlaybackQueueSnapshot.rebuiltWithAvailable(
    availableIds: Set<Long>,
    durationsMs: Map<Long, Long> = emptyMap()
): PlaybackQueueSnapshot {
    val available = availableIds.filter { it >= 0L }.toSet()
    fun survivors(ids: List<Long>): List<Long> =
        ids.filter { it >= 0L && it in available }.distinct()

    val effective = survivors(queueIds)
    if (effective.isEmpty()) {
        return copy(
            queueIds = emptyList(),
            originalIds = emptyList(),
            currentId = null,
            queueIndex = -1,
            positionMs = 0L
        )
    }
    val surviving = effective.toSet()
    val chosen: Long = when {
        currentId != null && currentId in surviving -> currentId
        else -> {
            val rawIndex = currentId?.let { queueIds.indexOf(it) } ?: -1
            val next = if (rawIndex >= 0) queueIds.drop(rawIndex + 1).firstOrNull { it in surviving } else null
            val previous = if (rawIndex > 0) queueIds.take(rawIndex).lastOrNull { it in surviving } else null
            next ?: previous ?: effective.first()
        }
    }
    val position = if (chosen != currentId) {
        0L
    } else {
        val clamped = positionMs.coerceAtLeast(0L)
        val duration = durationsMs[chosen]
        if (duration != null && duration >= 0L) clamped.coerceAtMost(duration) else clamped
    }
    return copy(
        queueIds = effective,
        originalIds = if (shuffle) survivors(originalIds ?: queueIds) else null,
        currentId = chosen,
        queueIndex = effective.indexOf(chosen),
        positionMs = position
    )
}
