package com.nexus.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistCodecTest {
    @Test
    fun v2RoundTripPreservesOrderDuplicatesAndEmptyPlaylist() {
        val playlists = linkedMapOf(
            "Favoritas do carro" to listOf(3L, 1L, 3L, 2L),
            "Vazia" to emptyList(),
            "Só uma" to listOf(42L)
        )

        val encoded = PlaylistCodec.encode(playlists)

        assertTrue(encoded.startsWith("v2|"))
        assertEquals(playlists, PlaylistCodec.decode(encoded))
    }

    @Test
    fun v2RoundTripPreservesTrickyNames() {
        val playlists = linkedMapOf(
            "Aspas \"duplas\" e barra\\invertida" to listOf(7L),
            "Quebra\nde linha\te tab" to listOf(8L, 8L),
            "Música çãõ 🎵" to listOf(9L)
        )

        assertEquals(playlists, PlaylistCodec.decode(PlaylistCodec.encode(playlists)))
    }

    @Test
    fun v2EncodeEmitsExactFormat() {
        assertEquals(
            "v2|{\"Ações\":[3,1,3]}",
            PlaylistCodec.encode(linkedMapOf("Ações" to listOf(3L, 1L, 3L)))
        )
        assertEquals("v2|{}", PlaylistCodec.encode(emptyMap()))
    }

    @Test
    fun v1MigrationDedupesFirstOccurrenceAndDropsNonPositiveIds() {
        val decoded = PlaylistCodec.decode("""{"Mix":[3,1,3,2,1,0,-5],"Outra":[7,7]}""")

        assertEquals(listOf(3L, 1L, 2L), decoded?.get("Mix"))
        assertEquals(listOf(7L), decoded?.get("Outra"))
    }

    @Test
    fun decodeRejectsCorruptAndEmptyInput() {
        assertNull(PlaylistCodec.decode(null))
        assertNull(PlaylistCodec.decode(""))
        assertNull(PlaylistCodec.decode("v2|"))
        assertNull(PlaylistCodec.decode("v2|{quebrado"))
        assertNull(PlaylistCodec.decode("v2|{\"A\":[1.5]}"))
        assertNull(PlaylistCodec.decode("v2|{\"A\":[\"x\"]}"))
        assertNull(PlaylistCodec.decode("v3|{\"A\":[1]}"))
        assertNull(PlaylistCodec.decode("não é json"))
    }

    @Test
    fun appendIfAbsentKeepsExistingAndAppendsNew() {
        assertEquals(listOf(1L, 2L), appendIfAbsent(listOf(1L, 2L), 2L))
        assertEquals(listOf(1L, 2L, 3L), appendIfAbsent(listOf(1L, 2L), 3L))
        assertEquals(listOf(5L, 5L), appendIfAbsent(listOf(5L, 5L), 5L))
    }

    @Test
    fun removeAllOccurrencesDropsEveryCopy() {
        assertEquals(listOf(2L, 3L), removeAllOccurrences(listOf(1L, 2L, 1L, 3L, 1L), 1L))
        assertEquals(listOf(1L, 2L), removeAllOccurrences(listOf(1L, 2L), 9L))
    }

    @Test
    fun suggestedQueueNameWithoutConflictIsBase() {
        assertEquals("Fila atual", suggestedQueuePlaylistName(emptySet()))
        assertEquals("Fila atual", suggestedQueuePlaylistName(setOf("Outra playlist", "Fila atual (2)")))
    }

    @Test
    fun suggestedQueueNameSkipsExistingSuffixes() {
        assertEquals("Fila atual (2)", suggestedQueuePlaylistName(setOf("Fila atual")))
        assertEquals(
            "Fila atual (4)",
            suggestedQueuePlaylistName(setOf("Fila atual", "Fila atual (2)", "Fila atual (3)", "Outra"))
        )
        assertEquals(
            "Fila atual (2)",
            suggestedQueuePlaylistName(setOf("Fila atual", "Fila atual (3)"))
        )
    }

    @Test
    fun suggestedImportedPlaylistNameKeepsExistingPlaylistAndFindsNextSuffix() {
        assertEquals("Mix", suggestedImportedPlaylistName("Mix", setOf("Outra")))
        assertEquals("Mix (3)", suggestedImportedPlaylistName("Mix", setOf("Mix", "Mix (2)")))
        assertEquals("Playlist importada (2)", suggestedImportedPlaylistName(" ", setOf("Playlist importada")))
    }

    @Test
    fun reservedNamesAreFavoritesAndSmartPrefixed() {
        assertTrue(isReservedPlaylistName("♥ Favoritas"))
        assertTrue(isReservedPlaylistName("smart:most"))
        assertTrue(isReservedPlaylistName("smart:"))
        assertTrue(!isReservedPlaylistName("Smart: x"))
        assertTrue(!isReservedPlaylistName("Minha smart: lista"))
        assertTrue(!isReservedPlaylistName("Favoritas"))
    }
}
