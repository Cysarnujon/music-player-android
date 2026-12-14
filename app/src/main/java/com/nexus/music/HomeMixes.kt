package com.nexus.music

/**
 * Home category mixes: one shelf per category (artists, albums, genres,
 * decades, playlists) instead of a single mixed row, and a global
 * round-robin allocation so no track appears in two mixes (or twice in
 * the same mix) even when the underlying groups overlap — a song belongs
 * to an artist, an album, a genre and a decade at the same time.
 */
enum class MixCategory(val shelfTitle: String) {
    ARTISTA("Mixes de artistas"),
    ALBUM("Mixes de álbuns"),
    GENERO("Mixes de gêneros"),
    DECADA("Mixes por década"),
    PLAYLIST("Mixes de playlists")
}

/** A mix before de-duplication: shuffled source tracks of one group. */
data class MixCandidate(
    val category: MixCategory,
    val label: String,
    val subtitle: String = "",
    val sourceTracks: List<MusicTrack>,
    val minTracks: Int
)

/** A mix after allocation: tracks are unique across all mixes. */
data class HomeMix(
    val category: MixCategory,
    val label: String,
    val subtitle: String = "",
    val tracks: List<MusicTrack>
)

/**
 * Round-robin allocation across [candidateSources] (in priority order):
 * in each round every mix takes its next still-unused track, so contested
 * tracks (same song in several groups) go to the earliest mix of the
 * round and no mix starves the others. Returns one aligned list per
 * candidate (possibly empty), each capped at [maxPerMix] and preserving
 * the source order. Generic over the track type for unit testing.
 */
fun <T> allocateMixTracks(
    candidateSources: List<List<T>>,
    trackId: (T) -> Long,
    maxPerMix: Int
): List<List<T>> {
    val usedIds = mutableSetOf<Long>()
    val results = List(candidateSources.size) { mutableListOf<T>() }
    val cursors = IntArray(candidateSources.size)
    var progressed = true
    while (progressed) {
        progressed = false
        for (index in candidateSources.indices) {
            if (results[index].size >= maxPerMix) continue
            val source = candidateSources[index]
            while (cursors[index] < source.size && trackId(source[cursors[index]]) in usedIds) {
                cursors[index]++
            }
            if (cursors[index] < source.size) {
                val track = source[cursors[index]++]
                usedIds += trackId(track)
                results[index] += track
                progressed = true
            }
        }
    }
    return results
}

/**
 * Allocates [candidates] globally without repeated tracks and drops the
 * mixes that end up below their [MixCandidate.minTracks] after
 * de-duplication, instead of showing starved mixes.
 */
fun buildHomeMixes(candidates: List<MixCandidate>, maxPerMix: Int = 30): List<HomeMix> {
    val allocated = allocateMixTracks(
        candidateSources = candidates.map { it.sourceTracks },
        trackId = { it.id },
        maxPerMix = maxPerMix
    )
    return candidates.zip(allocated).mapNotNull { (candidate, tracks) ->
        if (tracks.size >= candidate.minTracks) {
            HomeMix(candidate.category, candidate.label, candidate.subtitle, tracks)
        } else {
            null
        }
    }
}
