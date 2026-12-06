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
        // Replace only after the MediaStore scan completed successfully.
        // The transaction prevents a partially refreshed library from being visible.
        dao.replaceAll(tracks.map(MusicTrackEntity::from))
    }
}
