package com.nexus.music

/**
 * Home category mixes: one shelf per category (artists, albums, genres,
 * years, playlists) with a complete mix for EVERY group in the library —
 * each artist, album, genre and year present in the collection, plus every
 * user playlist. A mix holds all tracks of its group (daily-seeded shuffle
 * applied by the caller), de-duplicated within the mix.
 *
 * Cross-category repeats are inherent to completeness: a song is in its
 * artist, album, genre and year groups at the same time, so it appears in
 * each of those mixes. What never repeats is inside a single mix.
 */
enum class MixCategory(val shelfTitle: String) {
    ARTISTA("Mixes de artistas"),
    ALBUM("Mixes de álbuns"),
    GENERO("Mixes de gêneros"),
    ANO("Mixes por ano"),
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

/** A mix after de-duplication: no track repeated inside it. */
data class HomeMix(
    val category: MixCategory,
    val label: String,
    val subtitle: String = "",
    val tracks: List<MusicTrack>
)

/** First mix track plus its complete queue payload, preserving mix order. */
data class HomeMixPlaybackRequest<T>(val selectedTrack: T, val sourceTracks: List<T>)

fun <T> homeMixPlaybackRequest(mixTracks: List<T>): HomeMixPlaybackRequest<T>? =
    mixTracks.firstOrNull()?.let { HomeMixPlaybackRequest(it, mixTracks) }

/** Artist identity plus the complete library collection for that identity. */
data class HomeArtistTrackGroup<T>(val artistName: String, val tracks: List<T>)

/**
 * Groups artist credits by normalized identity, preferring the most frequent
 * spelling persisted in Room for the label. Track and credit order are kept;
 * a track is added only once to the same normalized artist within that track.
 */
fun <T> groupHomeArtistTracks(
    tracks: List<T>,
    canonicalArtistCounts: Iterable<Pair<String, Int>>,
    artistCredits: (T) -> List<String>
): List<HomeArtistTrackGroup<T>> {
    val canonicalByKey = linkedMapOf<String, Pair<String, Int>>()
    canonicalArtistCounts.forEach { (name, count) ->
        val key = LocalMetadata.normalizeName(name)
        if (key.isNotEmpty()) {
            val existing = canonicalByKey[key]
            if (existing == null || count > existing.second ||
                (count == existing.second && name < existing.first)
            ) {
                canonicalByKey[key] = name to count
            }
        }
    }

    val fallbackNameByKey = linkedMapOf<String, String>()
    val tracksByKey = linkedMapOf<String, MutableList<T>>()
    tracks.forEach { track ->
        val seenKeys = HashSet<String>()
        artistCredits(track).forEach { credit ->
            val key = LocalMetadata.normalizeName(credit)
            if (key.isNotEmpty() && seenKeys.add(key)) {
                fallbackNameByKey.putIfAbsent(key, canonicalByKey[key]?.first ?: credit)
                tracksByKey.getOrPut(key) { mutableListOf() }.add(track)
            }
        }
    }
    return tracksByKey.map { (key, groupTracks) ->
        HomeArtistTrackGroup(fallbackNameByKey.getValue(key), groupTracks)
    }
}

/** First occurrence per track id, order preserved. Generic for unit tests. */
fun <T> distinctTracksById(tracks: List<T>, trackId: (T) -> Long): List<T> =
    tracks.distinctBy(trackId)

/**
 * Builds one complete mix per candidate, dropping candidates below their
 * [MixCandidate.minTracks] after in-mix de-duplication.
 */
fun buildHomeMixes(candidates: List<MixCandidate>): List<HomeMix> =
    candidates.mapNotNull { candidate ->
        val tracks = distinctTracksById(candidate.sourceTracks) { it.id }
        if (tracks.size >= candidate.minTracks) {
            HomeMix(candidate.category, candidate.label, candidate.subtitle, tracks)
        } else {
            null
        }
    }
