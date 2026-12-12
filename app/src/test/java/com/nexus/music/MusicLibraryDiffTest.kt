package com.nexus.music

import com.nexus.music.data.MusicTrackEntity
import com.nexus.music.data.planMusicLibraryDiff
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicLibraryDiffTest {
    private fun entity(
        id: Long,
        title: String = "Track $id",
        genre: String = "Rock"
    ) = MusicTrackEntity(
        id = id,
        title = title,
        artist = "Artist",
        album = "Album",
        year = 2020,
        genre = genre,
        folder = "Music",
        duration = 180_000L,
        uri = "content://media/external/audio/media/$id",
        albumId = 1L
    )

    @Test
    fun identicalLibraryProducesEmptyDiff() {
        val cached = listOf(entity(1), entity(2), entity(3))

        val diff = planMusicLibraryDiff(cached, cached.map { it.copy() })

        assertTrue(diff.deleteIds.isEmpty())
        assertTrue(diff.upserts.isEmpty())
    }

    @Test
    fun newTrackIsOnlyAnUpsert() {
        val cached = listOf(entity(1), entity(2))
        val fresh = cached + entity(3)

        val diff = planMusicLibraryDiff(cached, fresh)

        assertTrue(diff.deleteIds.isEmpty())
        assertEquals(listOf(entity(3)), diff.upserts)
    }

    @Test
    fun removedTrackIsOnlyADelete() {
        val cached = listOf(entity(1), entity(2), entity(3))
        val fresh = listOf(entity(1), entity(3))

        val diff = planMusicLibraryDiff(cached, fresh)

        assertEquals(listOf(2L), diff.deleteIds)
        assertTrue(diff.upserts.isEmpty())
    }

    @Test
    fun changedMetadataIsUpsertedWithoutTouchingOthers() {
        val cached = listOf(entity(1), entity(2))
        val renamed = entity(2, title = "New title")
        val fresh = listOf(entity(1), renamed)

        val diff = planMusicLibraryDiff(cached, fresh)

        assertTrue(diff.deleteIds.isEmpty())
        assertEquals(listOf(renamed), diff.upserts)
    }
}
