package com.nexus.music

import org.junit.Assert.assertEquals
import org.junit.Test

class MetadataLookupTest {

    @Test
    fun duoNamesWithAmpersandMatchCuratedKeysWrittenWithE() {
        assertEquals(
            "henrique e juliano",
            MetadataLookupService.normalizeName("Henrique & Juliano")
        )
        assertEquals(
            "Sertanejo",
            MetadataLookupService.curatedArtistGenres[
                MetadataLookupService.normalizeName("Henrique & Juliano")
            ]
        )
        assertEquals(
            "Sertanejo",
            MetadataLookupService.curatedArtistGenres[
                MetadataLookupService.normalizeName("Jorge & Mateus")
            ]
        )
    }

    @Test
    fun accentsAndCaseAreNormalized() {
        assertEquals(
            "gusttavo lima",
            MetadataLookupService.normalizeName("  Gusttavo Lima ")
        )
        assertEquals(
            "ze neto e cristiano",
            MetadataLookupService.normalizeName("Zé Neto & Cristiano")
        )
    }
}
