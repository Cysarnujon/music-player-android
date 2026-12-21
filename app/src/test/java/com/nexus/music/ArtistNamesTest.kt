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
    fun commaCreditsSplitAndCombineWithFeatCredits() {
        assertEquals(listOf("Artist A"), ArtistNames.splitCommaCredits("Artist A"))
        assertEquals(listOf("Artist A", "Artist B"), ArtistNames.splitCommaCredits("Artist A,Artist B"))
        assertEquals(listOf("Artist A", "Artist B"), ArtistNames.splitCommaCredits("Artist A, Artist B"))
        assertEquals(listOf("Artist A", "B", "C"), ArtistNames.splitCommaCredits("Artist A, B feat. C"))
        assertEquals(listOf("Artist A", "B", "C"), ArtistNames.splitCommaCredits("Artist A feat. B, C"))
        assertEquals(
            listOf("A", "B", "C", "D", "E"),
            ArtistNames.splitCommaCredits("A, B feat. C, D part. E")
        )
    }

    @Test
    fun commaCreditsTrimSkipEmptyAndDedupeByFirstPosition() {
        assertEquals(listOf("A", "B"), ArtistNames.splitCommaCredits("  A  ,  B "))
        assertEquals(listOf("A", "B"), ArtistNames.splitCommaCredits("A,,B,"))
        assertEquals(listOf("A", "B"), ArtistNames.splitCommaCredits("A, B, A"))
        assertEquals(listOf("A", "B", "C"), ArtistNames.splitCommaCredits("A,B,C"))
        assertEquals(listOf("A", "B", "C", "D"), ArtistNames.splitCommaCredits("A, B, C, D"))
    }

    @Test
    fun commaCreditsBlankInputIsEmptyWithoutUnknownFallback() {
        assertEquals(emptyList<String>(), ArtistNames.splitCommaCredits(""))
        assertEquals(emptyList<String>(), ArtistNames.splitCommaCredits("   "))
        assertEquals(emptyList<String>(), ArtistNames.splitCommaCredits(" , ,"))
    }

    @Test
    fun canonicalCommaArtistFieldPreservesSegmentInternals() {
        assertEquals("A feat. B", ArtistNames.canonicalCommaArtistField("A feat. B"))
        assertEquals("A, B, C", ArtistNames.canonicalCommaArtistField("A,B , C"))
        assertEquals("A, B", ArtistNames.canonicalCommaArtistField("A,,B,"))
        assertEquals("A, B", ArtistNames.canonicalCommaArtistField("A, B"))
        assertEquals("A, A", ArtistNames.canonicalCommaArtistField("A,A"))
        assertEquals("", ArtistNames.canonicalCommaArtistField(""))
        assertEquals("", ArtistNames.canonicalCommaArtistField("   "))
        assertEquals("", ArtistNames.canonicalCommaArtistField(" , ,"))
    }

    private fun credit(raw: String, vararg credits: String) =
        ArtistNames.ArtistCreditInput(raw, credits.toList())

    @Test
    fun analysisGroupsByNormalizedKeyCaseAccentsSpacesAndAmpersand() {
        val result = ArtistNames.analyzeArtistCredits(
            listOf(
                credit("José", "José"),
                credit("JOSE", "JOSE"),
                credit("jose", "  jose  "),
                credit("X & Y", "X & Y"),
                credit("x e y", "x e y")
            )
        )
        assertEquals(2, result.variantGroups.size)
        val jose = result.variantGroups.first { it.key == "jose" }
        assertEquals(3, jose.totalTracks)
        val xy = result.variantGroups.first { it.key == "x e y" }
        assertEquals(2, xy.totalTracks)
    }

    @Test
    fun analysisCountsRepeatedCreditOncePerTrack() {
        val result = ArtistNames.analyzeArtistCredits(
            listOf(
                credit("A", "A", "A", "A"),
                credit("A", "A"),
                credit("a", "a")
            )
        )
        val group = result.groups.single()
        assertEquals(2, group.forms.first { it.form == "A" }.tracks)
        assertEquals(1, group.forms.first { it.form == "a" }.tracks)
        assertEquals(3, group.totalTracks)
    }

    @Test
    fun analysisCandidateIsMostFrequentWithFirstOccurrenceTieBreak() {
        val frequent = ArtistNames.analyzeArtistCredits(
            listOf(credit("b", "b"), credit("B", "B"), credit("B", "B"))
        )
        assertEquals("B", frequent.groups.single().candidate)

        val tied = ArtistNames.analyzeArtistCredits(
            listOf(credit("B", "B"), credit("b", "b"))
        )
        assertEquals("B", tied.groups.single().candidate)
    }

    @Test
    fun analysisCountsUnknownAndBlankOutsideGroups() {
        val result = ArtistNames.analyzeArtistCredits(
            listOf(
                credit("", ArtistNames.UNKNOWN),
                credit("   ", ArtistNames.UNKNOWN),
                credit("<unknown>", ArtistNames.UNKNOWN),
                credit("Someone", ArtistNames.UNKNOWN),
                credit("Someone", "Someone")
            )
        )
        assertEquals(5, result.analyzedTracks)
        assertEquals(4, result.unknownTracks)
        assertEquals(listOf("Someone"), result.groups.flatMap { it.forms.map { form -> form.form } })
        assertEquals(0, result.variantGroups.size)
    }

    @Test
    fun analysisCountsTracksWithCommaInRawArtist() {
        val result = ArtistNames.analyzeArtistCredits(
            listOf(
                credit("A, B", "A, B"),
                credit("C", "C"),
                credit("", ArtistNames.UNKNOWN)
            )
        )
        assertEquals(1, result.commaTracks)
    }

    @Test
    fun analysisReportIsDeterministicByTotalDescThenKey() {
        val result = ArtistNames.analyzeArtistCredits(
            listOf(
                credit("zeta", "zeta"), credit("zeta", "zeta"), credit("zeta", "zeta"),
                credit("ZETA", "ZETA"), credit("ZETA", "ZETA"),
                credit("alpha", "alpha"), credit("alpha", "alpha"),
                credit("ALPHA", "ALPHA")
            )
        )
        val report = ArtistNames.artistAnalysisReport(result)
        val zetaLine = report.lineSequence().first { it.contains("candidata `zeta`") }
        val alphaLine = report.lineSequence().first { it.contains("candidata `alpha`") }
        assertEquals("`zeta` (3×) · `ZETA` (2×) → candidata `zeta` — 5 faixas", zetaLine)
        assertEquals("`alpha` (2×) · `ALPHA` (1×) → candidata `alpha` — 3 faixas", alphaLine)
        assertEquals(true, report.indexOf(zetaLine) < report.indexOf(alphaLine))
        assertEquals(true, report.contains("Faixas analisadas: 8"))
        assertEquals(true, report.contains("Grupos com variantes de grafia: 2"))
    }

    @Test
    fun analysisReportSanitizesUnsafeFormsToOneLine() {
        val result = ArtistNames.analyzeArtistCredits(
            listOf(
                credit("A`B", "A`B"),
                credit("a`b", "a`b")
            )
        )
        val line = ArtistNames.formatArtistVariantLine(result.variantGroups.single())
        assertEquals("`A'B` (1×) · `a'b` (1×) → candidata `A'B` — 2 faixas", line)
    }

    @Test
    fun analysisEmptyInputIsZeroed() {
        val result = ArtistNames.analyzeArtistCredits(emptyList())
        assertEquals(0, result.analyzedTracks)
        assertEquals(0, result.groups.size)
        assertEquals(0, result.unknownTracks)
        assertEquals(0, result.commaTracks)
        assertEquals(true, ArtistNames.artistAnalysisReport(result).contains("Nenhuma divergência de grafia encontrada."))
    }

    @Test
    fun libraryCreditsSplitCommaAndSlashLists() {
        assertEquals(listOf("A", "B", "C"), ArtistNames.allArtistsOf("A, B, C", ""))
        assertEquals(listOf("A", "B"), ArtistNames.allArtistsOf("A,B", ""))
        assertEquals(listOf("AgroPlay", "Léo Santana"), ArtistNames.allArtistsOf("AgroPlay/ Léo Santana", ""))
        assertEquals(listOf("A", "B"), ArtistNames.allArtistsOf("A/B", ""))
        assertEquals(listOf("A", "B"), ArtistNames.allArtistsOf("A / B", ""))
        assertEquals(listOf("A", "B", "C", "D"), ArtistNames.allArtistsOf("A, B/C feat. D", ""))
        assertEquals(listOf("A", "B", "C"), ArtistNames.splitCommaCredits("A/B, C"))
    }

    @Test
    fun libraryCreditsKeepConsecratedSingleActsIntact() {
        assertEquals(listOf("AC/DC"), ArtistNames.allArtistsOf("AC/DC", ""))
        assertEquals(listOf("Earth, Wind & Fire"), ArtistNames.allArtistsOf("Earth, Wind & Fire", ""))
        assertEquals(listOf("ac/dc"), ArtistNames.allArtistsOf("ac/dc", ""))
    }

    @Test
    fun libraryCreditsDropEmptySlashAndCommaSegments() {
        assertEquals(listOf("A"), ArtistNames.allArtistsOf("/A/", ""))
        assertEquals(listOf("A", "B"), ArtistNames.allArtistsOf("A//B", ""))
        assertEquals(listOf("A"), ArtistNames.allArtistsOf(",A,", ""))
        assertEquals(listOf("A", "B"), ArtistNames.allArtistsOf("A, /B", ""))
    }

    @Test
    fun libraryCreditsUnknownOnlyWhenNothingRemains() {
        assertEquals(listOf(ArtistNames.UNKNOWN), ArtistNames.allArtistsOf("", ""))
        assertEquals(listOf(ArtistNames.UNKNOWN), ArtistNames.allArtistsOf(" , / ", ""))
        assertEquals(listOf(ArtistNames.UNKNOWN), ArtistNames.allArtistsOf("<unknown>", ""))
    }

    @Test
    fun primaryArtistOfKeepsCurrentRulesDespiteLibrarySplit() {
        assertEquals("A, B", ArtistNames.primaryArtistOf("A, B", ""))
        assertEquals("A/B", ArtistNames.primaryArtistOf("A/B", ""))
        assertEquals("A", ArtistNames.primaryArtistOf("A feat. B", ""))
    }

    @Test
    fun canonicalCreditsResolveCaseVariantsToMostFrequent() {
        val inputs = List(10) { listOf("1Kilo") } + List(3) { listOf("1kilo") }
        val resolved = ArtistNames.canonicalArtistCredits(inputs)
        assertEquals(13, resolved.size)
        assertEquals(true, resolved.all { it == listOf("1Kilo") })
    }

    @Test
    fun canonicalCreditsTieBreaksByFirstOccurrence() {
        val resolved = ArtistNames.canonicalArtistCredits(
            listOf(listOf("b"), listOf("B"), listOf("B"), listOf("b"))
        )
        assertEquals(true, resolved.all { it == listOf("b") })
    }

    @Test
    fun canonicalCreditsGroupAccentsAndCase() {
        val inputs = listOf(listOf("Ádan"), listOf("ádan"), listOf("Ádan"))
        val resolved = ArtistNames.canonicalArtistCredits(inputs)
        assertEquals(true, resolved.all { it == listOf("Ádan") })
    }

    @Test
    fun canonicalCreditsCountDuplicateInSameTrackOnce() {
        val resolved = ArtistNames.canonicalArtistCredits(
            listOf(listOf("A", "A", "a"))
        )
        assertEquals(listOf("A"), resolved.single())
    }

    @Test
    fun canonicalCreditsExistingPersistedFormWinsTieOverNew() {
        val resolved = ArtistNames.canonicalArtistCredits(
            creditsPerTrack = listOf(listOf("1Kilo")),
            existingCounts = mapOf("1kilo" to 3)
        )
        assertEquals(listOf(listOf("1kilo")), resolved)
    }

    @Test
    fun canonicalArtistMatchIgnoresCaseAndAccents() {
        assertEquals(true, ArtistNames.containsCanonicalArtist(listOf("Jose", "Feat. B"), "JOSÉ"))
        assertEquals(false, ArtistNames.containsCanonicalArtist(listOf("Artist A"), "Artist B"))
    }

    @Test
    fun rawArtistNameResolvesToExactPersistedCanonicalSpelling() {
        assertEquals("José", ArtistNames.resolveCanonicalArtistName("JOSE", listOf("Álbum", "José")))
        assertEquals(null, ArtistNames.resolveCanonicalArtistName("Artista ausente", listOf("José")))
    }

    @Test
    fun primaryArtistIsTheFirstCredit() {
        assertEquals(
            "Artist A",
            ArtistNames.primaryArtistOf("Artist A feat. Artist B", "Song")
        )
    }
}
