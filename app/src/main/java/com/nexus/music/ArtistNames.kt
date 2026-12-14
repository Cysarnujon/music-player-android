package com.nexus.music

/**
 * Splits credited artist strings into individual artists.
 *
 * Music metadata routinely credits several artists in one field —
 * "Artist A feat. Artist B", "A & B", "A, B", Brazilian "A part. B" — and
 * featured names also hide in titles ("Song (part. B)", "Song [feat. B]",
 * "Song feat. B"). Grouping by the raw string made a featured artist
 * invisible in artist lists/mixes; these helpers expose every credited
 * name while the original metadata string stays untouched for display.
 * Trade-off: separators are split even inside occasional brand names
 * that contain them ("Earth, Wind & Fire" would split) — collaboration
 * credits are far more common in a local library than such brands.
 */
object ArtistNames {

    const val UNKNOWN = "Artista desconhecido"

    private val FEAT_SEPARATOR = Regex(
        "\\s+(?:feat\\.?|ft\\.?|featuring|part\\.)\\s+",
        RegexOption.IGNORE_CASE
    )

    private val NAME_SEPARATOR = Regex(
        "\\s*&\\s*|\\s*,\\s*|\\s+and\\s+",
        RegexOption.IGNORE_CASE
    )

    private val TITLE_FEAT_BRACKET = Regex(
        "[(\\[]\\s*(?:part\\.?|feat\\.?|ft\\.?|featuring|participação(?: especial)?)\\s+([^)\\]]+)[)\\]]",
        RegexOption.IGNORE_CASE
    )

    private fun splitNames(part: String): List<String> =
        part.split(NAME_SEPARATOR)
            .map { it.trim() }
            .filter { it.isNotEmpty() }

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
