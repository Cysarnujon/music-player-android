package com.nexus.music

/**
 * Splits credited artist strings into individual artists.
 *
 * Music metadata routinely credits a featured artist inside the main
 * field — "Artist A feat. Artist B", Brazilian "A part. B" — and
 * featured names also hide in titles ("Song (part. B)", "Song [feat. B]",
 * "Song feat. B"). Grouping by the raw string made a featured artist
 * invisible in artist lists/mixes; these helpers expose every credited
 * name while the original metadata string stays untouched for display.
 *
 * Only participation markers (feat./ft./featuring/part.) split. "&", ","
 * and "and" deliberately do NOT split in [splitArtistField]: that exclusion
 * is scoped to the primary identity (and consecrated band names) — duos
 * like "Henrique & Juliano" or "Chitãozinho & Xororó" and bands like
 * "Earth, Wind & Fire" are single artists there, not two people to
 * separate. A joint "A & B" collaboration credit therefore stays one
 * combined artist entry, which is the lesser error for real libraries.
 * Library credits are different: [libraryCredits] splits comma/slash
 * lists via [splitCommaCredits], except named single-act exceptions.
 */
object ArtistNames {

    const val UNKNOWN = "Artista desconhecido"

    private val FEAT_SEPARATOR = Regex(
        "\\s+(?:feat\\.?|ft\\.?|featuring|part\\.)\\s+",
        RegexOption.IGNORE_CASE
    )

    private val TITLE_FEAT_BRACKET = Regex(
        "[(\\[]\\s*(?:part\\.?|feat\\.?|ft\\.?|featuring|participação(?: especial)?)\\s+([^)\\]]+)[)\\]]",
        RegexOption.IGNORE_CASE
    )

    // One credited name as-is, trimmed. "&"/","/"and" inside it are part
    // of the act's name (duos and bands), never separators — see above.
    private fun splitNames(part: String): List<String> =
        listOf(part.trim()).filter { it.isNotEmpty() }

    /** Every artist credited in a raw artist field, in credit order. */
    fun splitArtistField(raw: String): List<String> {
        val cleaned = raw.trim()
        if (cleaned.isBlank() || cleaned.equals("<unknown>", ignoreCase = true)) {
            return listOf(UNKNOWN)
        }
        val names = cleaned.split(FEAT_SEPARATOR)
            .flatMap { splitNames(it) }
            .distinct()
        return names.ifEmpty { listOf(UNKNOWN) }
    }

    // Consecrated single acts whose NAME contains a credit separator:
    // never split them (compared via the app-wide normalizeName on the
    // whole raw field). Deliberately a tiny explicit list — no
    // segment-size heuristic.
    private val LIBRARY_SINGLE_ACT_EXCEPTIONS: Set<String> =
        listOf("Earth, Wind & Fire", "AC/DC")
            .map { LocalMetadata.normalizeName(it) }
            .toSet()

    /**
     * Separator-list credits (comma and slash): split on "," and "/" with
     * or without surrounding spaces, trim, drop empty/`<unknown>` segments,
     * run each segment through the feat. split, then de-duplicate keeping
     * first position. No UNKNOWN fallback — empty input yields an empty
     * list. Used by the editor chips and (outside the exceptions above)
     * by the library index via [libraryCredits].
     */
    fun splitCommaCredits(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        return raw.split(Regex("[,/]"))
            .flatMap { segment ->
                val cleaned = segment.trim()
                if (cleaned.isEmpty() || cleaned.equals("<unknown>", ignoreCase = true)) {
                    emptyList()
                } else {
                    cleaned.split(FEAT_SEPARATOR).flatMap { splitNames(it) }
                }
            }
            .distinct()
    }

    /**
     * Canonical comma spacing for the editor's artist field on save:
     * split only on commas, trim each segment, drop empty ones and rejoin
     * with ", " — preserving each segment's internal feat./part. format
     * and any duplicates. Empty input yields "".
     */
    fun canonicalCommaArtistField(raw: String): String =
        raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ")

    /** Featured artists named only inside the track title, if any. */
    fun featuredFromTitle(title: String): List<String> {
        val fromBrackets = TITLE_FEAT_BRACKET.findAll(title)
            .flatMap { match -> splitNames(match.groupValues[1]) }
            .toList()
        // Unbracketed "Song feat. B" suffixes: everything after the first
        // feat separator, minus any trailing parenthetical remark.
        val fromSuffix = if (FEAT_SEPARATOR.containsMatchIn(title)) {
            title.split(FEAT_SEPARATOR).drop(1).joinToString(" ")
                .substringBefore("(").substringBefore("[")
                .let { splitNames(it) }
        } else {
            emptyList()
        }
        return (fromBrackets + fromSuffix).distinct()
    }

    /**
     * Library credits: comma/slash-separated field credits (see
     * [splitCommaCredits]) plus title features, de-duplicated in order,
     * UNKNOWN only when nothing remains — except consecrated single acts
     * in [LIBRARY_SINGLE_ACT_EXCEPTIONS], which keep today's
     * [splitArtistField] behaviour. This feeds the track_artists index.
     */
    fun libraryCredits(artist: String, title: String): List<String> {
        val fieldCredits = if (LocalMetadata.normalizeName(artist) in LIBRARY_SINGLE_ACT_EXCEPTIONS) {
            splitArtistField(artist)
        } else {
            splitCommaCredits(artist)
        }
        val names = (fieldCredits + featuredFromTitle(title)).distinct()
        return names.ifEmpty { listOf(UNKNOWN) }
    }

    /** All credited artists of a track: library credits + title features. */
    fun allArtistsOf(artist: String, title: String): List<String> = libraryCredits(artist, title)

    fun allArtistsOf(track: MusicTrack): List<String> =
        allArtistsOf(track.artist, track.title)

    /** Matches a displayed canonical group against a track's raw credit forms. */
    fun containsCanonicalArtist(credits: List<String>, groupName: String): Boolean {
        val groupKey = LocalMetadata.normalizeName(groupName)
        return groupKey.isNotEmpty() && credits.any { LocalMetadata.normalizeName(it) == groupKey }
    }

    /** Resolves a displayed/raw spelling to the exact spelling in the persisted artist index. */
    fun resolveCanonicalArtistName(groupName: String, canonicalNames: Iterable<String>): String? {
        val groupKey = LocalMetadata.normalizeName(groupName)
        if (groupKey.isEmpty()) return null
        return canonicalNames.firstOrNull { LocalMetadata.normalizeName(it) == groupKey }
    }

    /**
     * The first credited artist under the CURRENT (pre-library-split)
     * rules — deliberately unchanged by the comma/slash library split:
     * still derived from [splitArtistField] + title features, so genre
     * targets and album grouping keep their existing identity.
     */
    fun primaryArtistOf(artist: String, title: String): String {
        val names = (splitArtistField(artist) + featuredFromTitle(title)).distinct()
        return names.ifEmpty { listOf(UNKNOWN) }.first()
    }

    fun primaryArtistOf(track: MusicTrack): String = primaryArtistOf(track.artist, track.title)

    /**
     * Resolves every credit to its canonical spelling: credits are grouped
     * by [LocalMetadata.normalizeName], the canonical form is the
     * most frequent raw form (one vote per track per form), ties go to the
     * earliest first occurrence. [existingCounts] (forms already persisted
     * with their index counts) seeds the vote first, so a persisted form
     * wins ties against a newly arriving spelling. Returns per-track
     * resolved credits, de-duplicated in order. Pure; writes nothing.
     */
    fun canonicalArtistCredits(
        creditsPerTrack: List<List<String>>,
        existingCounts: Map<String, Int> = emptyMap()
    ): List<List<String>> {
        val votesByKey = linkedMapOf<String, LinkedHashMap<String, Int>>()
        fun vote(form: String, count: Int) {
            if (form.isBlank() || count <= 0) return
            val key = LocalMetadata.normalizeName(form)
            if (key.isEmpty()) return
            val forms = votesByKey.getOrPut(key) { linkedMapOf() }
            forms[form] = (forms[form] ?: 0) + count
        }
        existingCounts.forEach { (form, count) -> vote(form, count) }
        for (credits in creditsPerTrack) {
            for (form in credits.distinct()) vote(form, 1)
        }
        val canonicalByKey = votesByKey.mapValues { (_, forms) ->
            forms.entries.maxByOrNull { it.value }!!.key
        }
        return creditsPerTrack.map { credits ->
            credits.mapNotNull { form ->
                if (form.isBlank()) null else canonicalByKey[LocalMetadata.normalizeName(form)]
            }.distinct()
        }
    }

    /** Primitive per-track input for [analyzeArtistCredits] (no Android types). */
    data class ArtistCreditInput(val rawArtist: String, val credits: List<String>)

    /** One raw spelling form and in how many tracks it appears. */
    data class ArtistFormCount(val form: String, val tracks: Int)

    /** All spelling forms sharing one normalized key; [candidate] is the most frequent. */
    data class ArtistSpellingGroup(
        val key: String,
        val forms: List<ArtistFormCount>,
        val candidate: String,
        val totalTracks: Int
    )

    data class ArtistAnalysisResult(
        val analyzedTracks: Int,
        val groups: List<ArtistSpellingGroup>,
        val unknownTracks: Int,
        val commaTracks: Int
    ) {
        /** Groups with more than one raw spelling form. */
        val variantGroups: List<ArtistSpellingGroup> = groups.filter { it.forms.size > 1 }
    }

    /**
     * Read-only spelling-variant analysis over primitive credit inputs: the
     * caller builds each [ArtistCreditInput] from a track (raw artist field
     * + [allArtistsOf]). Grouping key is the app's existing
     * [LocalMetadata.normalizeName] (lowercase, diacritic-free,
     * "&" -> "e", collapsed spaces). Each distinct form counts once per
     * track. UNKNOWN/blank tracks are counted separately and never grouped.
     * Writes nothing.
     */
    fun analyzeArtistCredits(inputs: List<ArtistCreditInput>): ArtistAnalysisResult {
        val byKey = linkedMapOf<String, LinkedHashMap<String, Int>>()
        var unknownTracks = 0
        var commaTracks = 0
        for (input in inputs) {
            if (',' in input.rawArtist) commaTracks++
            val rawClean = input.rawArtist.trim()
            val isUnknown = rawClean.isEmpty() ||
                rawClean.equals("<unknown>", ignoreCase = true) ||
                input.credits.isEmpty() ||
                input.credits.all { it == UNKNOWN }
            if (isUnknown) {
                unknownTracks++
                continue
            }
            for (form in input.credits.distinct()) {
                if (form.isBlank() || form == UNKNOWN) continue
                val key = LocalMetadata.normalizeName(form)
                if (key.isEmpty()) continue
                val forms = byKey.getOrPut(key) { linkedMapOf() }
                forms[form] = (forms[form] ?: 0) + 1
            }
        }
        val groups = byKey.map { (key, formsByForm) ->
            val orderedForms = formsByForm.entries
                .mapIndexed { index, entry -> Triple(entry.key, entry.value, index) }
                .sortedWith(compareByDescending<Triple<String, Int, Int>> { it.second }.thenBy { it.third })
                .map { ArtistFormCount(it.first, it.second) }
            ArtistSpellingGroup(
                key = key,
                forms = orderedForms,
                candidate = orderedForms.first().form,
                totalTracks = orderedForms.sumOf { it.tracks }
            )
        }
        return ArtistAnalysisResult(inputs.size, groups, unknownTracks, commaTracks)
    }

    /** One report line for a variant group; unsafe forms are sanitized to one line. */
    fun formatArtistVariantLine(group: ArtistSpellingGroup): String {
        fun shown(form: String): String =
            "`" + form.replace("`", "'").replace(Regex("[\\r\\n]+"), " ") + "`"
        val formsText = group.forms.joinToString(" · ") { "${shown(it.form)} (${it.tracks}×)" }
        val tracksText = if (group.totalTracks == 1) "1 faixa" else "${group.totalTracks} faixas"
        return "$formsText → candidata ${shown(group.candidate)} — $tracksText"
    }

    /** Deterministic plain-text report: variant groups by total desc, then key. */
    fun artistAnalysisReport(result: ArtistAnalysisResult): String {
        val variants = result.variantGroups.sortedWith(
            compareByDescending<ArtistSpellingGroup> { it.totalTracks }.thenBy { it.key }
        )
        val report = StringBuilder()
        report.appendLine("Análise de artistas — Nexus Music")
        report.appendLine("Faixas analisadas: ${result.analyzedTracks}")
        report.appendLine("Grupos com variantes de grafia: ${variants.size}")
        report.appendLine("Faixas desconhecidas: ${result.unknownTracks}")
        report.appendLine("Faixas com vírgula no artista: ${result.commaTracks}")
        report.appendLine()
        if (variants.isEmpty()) {
            report.appendLine("Nenhuma divergência de grafia encontrada.")
        } else {
            variants.forEach { report.appendLine(formatArtistVariantLine(it)) }
        }
        return report.toString().trimEnd()
    }
}
