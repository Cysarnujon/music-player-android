package com.nexus.music

import org.junit.Assert.assertEquals
import org.junit.Test

class LocalMetadataTest {

    @Test
    fun duoNamesWithAmpersandMatchCuratedKeysWrittenWithE() {
        assertEquals(
            "henrique e juliano",
            LocalMetadata.normalizeName("Henrique & Juliano")
        )
        assertEquals(
            "Sertanejo",
            LocalMetadata.curatedArtistGenres[
                LocalMetadata.normalizeName("Henrique & Juliano")
            ]
        )
        assertEquals(
            "Sertanejo",
            LocalMetadata.curatedArtistGenres[
                LocalMetadata.normalizeName("Jorge & Mateus")
            ]
        )
    }

    @Test
    fun accentsAndCaseAreNormalized() {
        assertEquals(
            "gusttavo lima",
            LocalMetadata.normalizeName("  Gusttavo Lima ")
        )
        assertEquals(
            "ze neto e cristiano",
            LocalMetadata.normalizeName("Zé Neto & Cristiano")
        )
    }
}
