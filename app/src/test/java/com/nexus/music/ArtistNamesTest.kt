package com.nexus.music

import org.junit.Assert.assertEquals
import org.junit.Test

class ArtistNamesTest {

    @Test
    fun singleArtistStaysSingle() {
        assertEquals(listOf("Gusttavo Lima"), ArtistNames.splitArtistField("Gusttavo Lima"))
    }

    @Test
    fun featCreditSplitsIntoTwoArtists() {
        assertEquals(
            listOf("Artist A", "Artist B"),
            ArtistNames.splitArtistField("Artist A feat. Artist B")
        )
    }

    @Test
    fun ftAndFeaturingVariantsSplit() {
        assertEquals(
            listOf("Artist A", "Artist B"),
            ArtistNames.splitArtistField("Artist A ft. Artist B")
        )
        assertEquals(
            listOf("Artist A", "Artist B"),
            ArtistNames.splitArtistField("Artist A featuring Artist B")
        )
    }

    @Test
    fun brazilianPartCreditSplits() {
        assertEquals(
            listOf("Artist A", "Artist B"),
            ArtistNames.splitArtistField("Artist A part. Artist B")
        )
    }

    @Test
    fun duoAndBandNamesStayTogether() {
        // Established duos/bands are single artists: "&", "," and "and"
        // inside a name are part of the act, never separators.
        assertEquals(
            listOf("Henrique & Juliano"),
            ArtistNames.splitArtistField("Henrique & Juliano")
        )
        assertEquals(
            listOf("Chitãozinho & Xororó"),
            ArtistNames.splitArtistField("Chitãozinho & Xororó")
        )
        assertEquals(
            listOf("Earth, Wind & Fire"),
            ArtistNames.splitArtistField("Earth, Wind & Fire")
        )
        assertEquals(
            listOf("Simon & Garfunkel"),
            ArtistNames.splitArtistField("Simon & Garfunkel")
        )
    }

    @Test
    fun severalFeaturedArtistsAllSplit() {
        assertEquals(
            listOf("Artist A", "Artist B", "Artist C"),
            ArtistNames.splitArtistField("Artist A feat. Artist B feat. Artist C")
        )
        assertEquals(
            listOf("Artist A", "Artist B & Artist C"),
            ArtistNames.splitArtistField("Artist A feat. Artist B & Artist C")
        )
    }

    @Test
    fun featInTitleParenthesesIsRecognized() {
        assertEquals(
            listOf("Artist A", "Artist B"),
            ArtistNames.allArtistsOf("Artist A", "Song Name (part. Artist B)")
        )
        assertEquals(
            listOf("Artist A", "Artist B"),
            ArtistNames.allArtistsOf("Artist A", "Song Name [feat. Artist B]")
        )
    }

    @Test
    fun featInTitleSuffixWithoutParenthesesIsRecognized() {
        assertEquals(
            listOf("Artist A", "Artist B"),
            ArtistNames.allArtistsOf("Artist A", "Song Name feat. Artist B")
        )
    }

    @Test
    fun blankAndUnknownFallBackToUnknownArtist() {
        assertEquals(listOf("Artista desconhecido"), ArtistNames.splitArtistField(""))
        assertEquals(listOf("Artista desconhecido"), ArtistNames.splitArtistField("<unknown>"))
        assertEquals(
            listOf("Artista desconhecido"),
            ArtistNames.allArtistsOf("", "Some Song")
        )
    }

    @Test
    fun duplicatedCreditIsListedOnce() {
        assertEquals(
            listOf("Artist A", "Artist B"),
            ArtistNames.allArtistsOf("Artist A feat. Artist B", "Song (part. Artist B)")
        )
    }

    @Test
    fun primaryArtistIsTheFirstCredit() {
        assertEquals(
            "Artist A",
            ArtistNames.primaryArtistOf("Artist A feat. Artist B", "Song")
        )
    }
}
