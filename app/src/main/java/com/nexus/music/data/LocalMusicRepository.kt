package com.nexus.music.data

import android.content.SharedPreferences
import com.nexus.music.ArtistNames
import com.nexus.music.MusicTrack

/**
 * Persistent metadata index for the device's MediaStore audio collection.
 * MediaStore remains the authority for the actual audio files and content URIs.
 */
class LocalMusicRepository(
    private val dao: MusicTrackDao,
    private val prefs: SharedPreferences
) {
    companion object {
        // v1: feat.-only split, raw spellings. v2: comma/slash library
        // credits with canonical spelling resolution (see ArtistNames).
        const val ARTIST_INDEX_PARSER_VERSION = 2
        private const val KEY_ARTIST_INDEX_PARSER_VERSION = "artist_index_parser_version"
    }

    suspend fun cachedTracks(): List<MusicTrack> =
        dao.getAll().map(MusicTrackEntity::toMusicTrack)

    suspend fun cachedCount(): Int = dao.count()

    /** True before the first parsed-artist backfill (e.g. right after the v3 migration). */
    suspend fun artistIndexIsEmpty(): Boolean = dao.countTrackArtists() == 0

    /** True when the index is empty or was built by an older credit parser. */
    suspend fun artistIndexNeedsRebuild(): Boolean =
        artistIndexIsEmpty() || prefs.getInt(KEY_ARTIST_INDEX_PARSER_VERSION, 0) < ARTIST_INDEX_PARSER_VERSION

    suspend fun synchronizeFromMediaStore(tracks: List<MusicTrack>) {
        // Apply only the difference against the cached index (new/changed rows
        // upserted, removed ids deleted) inside one transaction, instead of
        // rewriting the whole table after every change. Only called with a
        // fully completed MediaStore scan, so a partial library is never visible.
        // The parsed-artist index is rebuilt in full (canonical spellings over
        // the whole library) when empty or built by an older parser version;
        // otherwise only upserted tracks are rewritten, with their credits
        // resolved against the spellings/counts already persisted.
        val fresh = tracks.map(MusicTrackEntity::from)
        val diff = planMusicLibraryDiff(dao.getAll(), fresh)
        val rebuildArtistIndex = artistIndexNeedsRebuild()
        if (diff.deleteIds.isNotEmpty() || diff.upserts.isNotEmpty() || rebuildArtistIndex) {
            val trackArtists: List<TrackArtistEntity> = if (rebuildArtistIndex) {
                val resolved = ArtistNames.canonicalArtistCredits(
                    tracks.map { ArtistNames.allArtistsOf(it) }
                )
                tracks.zip(resolved).flatMap { (track, credits) ->
                    credits.map { TrackArtistEntity(track.id, it) }
                }
            } else {
                val upsertIds = diff.upserts.mapTo(HashSet()) { it.id }
                val batch = tracks.filter { it.id in upsertIds }
                val existingCounts = dao.artistNameCounts().associate { it.name to it.trackCount }
                val resolved = ArtistNames.canonicalArtistCredits(
                    batch.map { ArtistNames.allArtistsOf(it) },
                    existingCounts
                )
                batch.zip(resolved).flatMap { (track, credits) ->
                    credits.map { TrackArtistEntity(track.id, it) }
                }
            }
            dao.applyDiff(
                deleteIds = diff.deleteIds,
                upserts = diff.upserts,
                trackArtists = trackArtists,
                rebuildArtistIndex = rebuildArtistIndex
            )
            if (rebuildArtistIndex) {
                prefs.edit().putInt(KEY_ARTIST_INDEX_PARSER_VERSION, ARTIST_INDEX_PARSER_VERSION).apply()
            }
        }
    }
}
