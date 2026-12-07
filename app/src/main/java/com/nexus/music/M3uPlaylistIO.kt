package com.nexus.music

import android.content.Context
import android.provider.MediaStore
import android.net.Uri

object M3uPlaylistIO {
    fun export(context: Context, tracks: List<MusicTrack>): String = buildString {
        append("#EXTM3U\n")
        tracks.forEach { track ->
            append("#EXTINF:")
            append((track.duration / 1000L).coerceAtLeast(0L))
            append(",")
            append(track.artist.replace("\n", " ").trim())
            append(" - ")
            append(track.title.replace("\n", " ").trim())
            append("\n")
            val path = runCatching {
                context.contentResolver.query(
                    track.uri,
                    arrayOf(MediaStore.Audio.Media.DATA),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
            }.getOrNull()
            append(path?.takeIf { it.isNotBlank() } ?: track.uri.toString())
            append("\n")
        }
    }

    fun import(context: Context, uri: Uri, library: List<MusicTrack>): List<MusicTrack> {
        val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readLines() }
            ?: return emptyList()
        val entries = raw.filter { it.isNotBlank() && !it.trimStart().startsWith("#") }
        val byUri = library.associateBy { it.uri.toString() }
        val byId = library.associateBy { it.id }
        val resolved = LinkedHashMap<Long, MusicTrack>()
        entries.forEach { entry ->
            val candidate = entry.trim()
            val track = byUri[candidate] ?: runCatching {
                val id = context.contentResolver.query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    arrayOf(MediaStore.Audio.Media._ID),
                    "${MediaStore.Audio.Media.DATA} = ?",
                    arrayOf(candidate),
                    null
                )?.use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else null }
                id?.let(byId::get)
            }.getOrNull()
            if (track != null && !resolved.containsKey(track.id)) resolved[track.id] = track
        }
        return resolved.values.toList()
    }
}
