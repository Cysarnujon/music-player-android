package com.nexus.music.data

import com.nexus.music.MusicTrack

/**
 * Persistent metadata index for the device's MediaStore audio collection.
 * MediaStore remains the authority for the actual audio files and content URIs.
 */
class LocalMusicRepository(private val dao: MusicTrackDao) {
    suspend fun cachedTracks(): List<MusicTrack> =
        dao.getAll().map(MusicTrackEntity::toMusicTrack)

    suspend fun cachedCount(): Int = dao.count()

    suspend fun synchronizeFromMediaStore(tracks: List<MusicTrack>) {
        // Apply only the difference against the cached index (new/changed rows
        // upserted, removed ids deleted) inside one transaction, instead of
        // rewriting the whole table after every change. Only called with a
        // fully completed MediaStore scan, so a partial library is never visible.
        val fresh = tracks.map(MusicTrackEntity::from)
        val diff = planMusicLibraryDiff(dao.getAll(), fresh)
        if (diff.deleteIds.isNotEmpty() || diff.upserts.isNotEmpty()) {
            dao.applyDiff(diff.deleteIds, diff.upserts)
        }
    }
}
