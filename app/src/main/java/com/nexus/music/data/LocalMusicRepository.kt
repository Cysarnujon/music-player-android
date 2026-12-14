package com.nexus.music.data

import com.nexus.music.ArtistNames
import com.nexus.music.MusicTrack

/**
 * Persistent metadata index for the device's MediaStore audio collection.
 * MediaStore remains the authority for the actual audio files and content URIs.
 */
class LocalMusicRepository(private val dao: MusicTrackDao) {
    suspend fun cachedTracks(): List<MusicTrack> =
        dao.getAll().map(MusicTrackEntity::toMusicTrack)

    suspend fun cachedCount(): Int = dao.count()

    /** True before the first parsed-artist backfill (e.g. right after the v3 migration). */
    suspend fun artistIndexIsEmpty(): Boolean = dao.countTrackArtists() == 0

    suspend fun synchronizeFromMediaStore(tracks: List<MusicTrack>) {
        // Apply only the difference against the cached index (new/changed rows
        // upserted, removed ids deleted) inside one transaction, instead of
        // rewriting the whole table after every change. Only called with a
        // fully completed MediaStore scan, so a partial library is never visible.
        // The parsed-artist index (feat. credits split into individual
        // artists) is backfilled in full when empty — right after the v3
        // migration the track diff alone would be empty — and otherwise
        // only rewritten for the upserted tracks.
        val fresh = tracks.map(MusicTrackEntity::from)
        val diff = planMusicLibraryDiff(dao.getAll(), fresh)
        val rebuildArtistIndex = artistIndexIsEmpty()
        if (diff.deleteIds.isNotEmpty() || diff.upserts.isNotEmpty() || rebuildArtistIndex) {
            val artistTracks = if (rebuildArtistIndex) {
                tracks
            } else {
                val upsertIds = diff.upserts.mapTo(HashSet()) { it.id }
                tracks.filter { it.id in upsertIds }
            }
            val trackArtists = artistTracks.flatMap { track ->
                ArtistNames.allArtistsOf(track).map { TrackArtistEntity(track.id, it) }
            }
            dao.applyDiff(
                deleteIds = diff.deleteIds,
                upserts = diff.upserts,
                trackArtists = trackArtists,
                rebuildArtistIndex = rebuildArtistIndex
            )
        }
    }
}
