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
 * and "and" deliberately do NOT split: they are how established acts are
 * named — duos like "Henrique & Juliano" or "Chitãozinho & Xororó" and
 * bands like "Earth, Wind & Fire" are single artists, not two people to
 * separate. A joint "A & B" collaboration credit therefore stays one
 * combined artist entry, which is the lesser error for real libraries.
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

    /**
     * Comma-separated credits for the editor only: split by comma, trim,
     * drop empty segments, run each segment through the feat. split, then
     * de-duplicate keeping first position. No UNKNOWN fallback — empty
     * input yields an empty list. Deliberately NOT used by [allArtistsOf]
     * or the library artist index in this slice.
     */
    fun splitCommaCredits(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        return raw.split(',')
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

    /** All credited artists of a track: field credits + title features. */
    fun allArtistsOf(artist: String, title: String): List<String> {
        val names = (splitArtistField(artist) + featuredFromTitle(title)).distinct()
        return names.ifEmpty { listOf(UNKNOWN) }
    }

    fun allArtistsOf(track: MusicTrack): List<String> =
        allArtistsOf(track.artist, track.title)

    /** The first credited artist — the identity used for album grouping. */
    fun primaryArtistOf(artist: String, title: String): String =
        allArtistsOf(artist, title).first()

    fun primaryArtistOf(track: MusicTrack): String = allArtistsOf(track).first()
}
