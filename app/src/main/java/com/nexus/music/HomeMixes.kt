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
