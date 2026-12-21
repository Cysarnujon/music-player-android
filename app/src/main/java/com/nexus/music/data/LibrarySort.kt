package com.nexus.music.data

/**
 * Pure sort selection for library lists (fatias seguintes ligam isto à UI/DAO).
 *
 * No Android/Room imports and no behaviour change yet: every fragment is a
 * constant coming only from these enums, never from external input, so a
 * future call site can append it to an existing `@Query`. Track/detail
 * fragments end in the deterministic tie-break
 * `title COLLATE NOCASE ASC, id ASC`; group fragments end in
 * `name COLLATE NOCASE ASC`. A null fragment means "no SQL ordering":
 * keep the current in-memory/saved order and do not append ORDER BY.
 *
 * YearGroupSort is separate because the current year-group default is the
 * aggregate `MAX(year) DESC`, which only has meaning in that grouped query
 * (for other groups `name` is plain text), so reusing GroupSort there would
 * be misleading.
 *
 * No sort by track/disc number (no such column in MusicTrackEntity) and no
 * sort by play count outside the smart playlists.
 */

/** Sorts for track lists (Músicas, search, group detail). Default = current. */
enum class TrackSort(val storedValue: String, private val fragment: String?) {
    TITLE_ASC("title_asc", "title COLLATE NOCASE ASC, id ASC"),
    TITLE_DESC("title_desc", "title COLLATE NOCASE DESC, id ASC"),
    ARTIST("artist_asc", "artist COLLATE NOCASE ASC, title COLLATE NOCASE ASC, id ASC"),
    ALBUM("album_asc", "album COLLATE NOCASE ASC, title COLLATE NOCASE ASC, id ASC"),
    YEAR_DESC("year_desc", "year DESC, title COLLATE NOCASE ASC, id ASC"),
    YEAR_ASC("year_asc", "year ASC, title COLLATE NOCASE ASC, id ASC"),
    RECENT("date_added_desc", "dateAdded DESC, title COLLATE NOCASE ASC, id ASC"),
    OLDEST("date_added_asc", "dateAdded ASC, title COLLATE NOCASE ASC, id ASC"),
    DURATION_ASC("duration_asc", "duration ASC, title COLLATE NOCASE ASC, id ASC"),
    DURATION_DESC("duration_desc", "duration DESC, title COLLATE NOCASE ASC, id ASC");

    fun orderByFragment(): String? = fragment

    companion object {
        val DEFAULT: TrackSort = TITLE_ASC

        fun fromStoredValue(value: String?): TrackSort =
            entries.firstOrNull { it.storedValue.equals(value?.trim(), ignoreCase = true) } ?: DEFAULT
    }
}

/** Sorts for name groups (Álbuns/Artistas/Gêneros/Pastas). Default = current. */
enum class GroupSort(val storedValue: String, private val fragment: String?) {
    NAME_ASC("name_asc", NAME_ASC_FRAGMENT),
    NAME_DESC("name_desc", "name COLLATE NOCASE DESC"),
    COUNT_DESC("count_desc", "trackCount DESC, name COLLATE NOCASE ASC"),
    COUNT_ASC("count_asc", "trackCount ASC, name COLLATE NOCASE ASC");

    fun orderByFragment(): String? = fragment

    companion object {
        val DEFAULT: GroupSort = NAME_ASC

        fun fromStoredValue(value: String?): GroupSort =
            entries.firstOrNull { it.storedValue.equals(value?.trim(), ignoreCase = true) } ?: DEFAULT
    }
}

/**
 * Sorts for the Ano group list only. Default = current `MAX(year) DESC`
 * (plus the name tie-break); name sorts there are the text `name` alias,
 * exactly as in `searchYearGroups`.
 */
enum class YearGroupSort(val storedValue: String, private val fragment: String?) {
    YEAR_DESC("year_desc", "MAX(year) DESC, name COLLATE NOCASE ASC"),
    YEAR_ASC("year_asc", "MAX(year) ASC, name COLLATE NOCASE ASC"),
    NAME_ASC("name_asc", NAME_ASC_FRAGMENT),
    NAME_DESC("name_desc", GroupSort.NAME_DESC.orderByFragment()),
    COUNT_DESC("count_desc", GroupSort.COUNT_DESC.orderByFragment()),
    COUNT_ASC("count_asc", GroupSort.COUNT_ASC.orderByFragment());

    fun orderByFragment(): String? = fragment

    companion object {
        val DEFAULT: YearGroupSort = YEAR_DESC

        fun fromStoredValue(value: String?): YearGroupSort =
            entries.firstOrNull { it.storedValue.equals(value?.trim(), ignoreCase = true) } ?: DEFAULT
    }
}

/**
 * Sorts for the playlist root list. Playlists today live in an ordered
 * in-memory map (`PlaylistCodec`), with no table/column of their own, so
 * INSERTION has no SQL fragment (null = keep map order); the NAME/COUNT
 * fragments only apply to a projection exposing the `name`/`trackCount`
 * aliases used by the group queries.
 */
enum class PlaylistSort(val storedValue: String, private val fragment: String?) {
    INSERTION("insertion", null),
    NAME_ASC("name_asc", NAME_ASC_FRAGMENT),
    NAME_DESC("name_desc", "name COLLATE NOCASE DESC"),
    COUNT_DESC("count_desc", "trackCount DESC, name COLLATE NOCASE ASC"),
    COUNT_ASC("count_asc", "trackCount ASC, name COLLATE NOCASE ASC");

    fun orderByFragment(): String? = fragment

    companion object {
        val DEFAULT: PlaylistSort = INSERTION

        fun fromStoredValue(value: String?): PlaylistSort =
            entries.firstOrNull { it.storedValue.equals(value?.trim(), ignoreCase = true) } ?: DEFAULT
    }
}

/**
 * Display-only sorts inside a playlist; the saved order on disk never
 * changes. SAVED_ORDER has no SQL fragment (null = keep saved ids order).
 * Directions: TITLE/ARTIST/ALBUM/DURATION ascending, YEAR and DATE_ADDED
 * descending (most recent first).
 */
enum class PlaylistDetailSort(val storedValue: String, private val fragment: String?) {
    SAVED_ORDER("saved_order", null),
    TITLE("title_asc", "title COLLATE NOCASE ASC, id ASC"),
    ARTIST("artist_asc", "artist COLLATE NOCASE ASC, title COLLATE NOCASE ASC, id ASC"),
    ALBUM("album_asc", "album COLLATE NOCASE ASC, title COLLATE NOCASE ASC, id ASC"),
    YEAR("year_desc", "year DESC, title COLLATE NOCASE ASC, id ASC"),
    DURATION("duration_asc", "duration ASC, title COLLATE NOCASE ASC, id ASC"),
    DATE_ADDED("date_added_desc", "dateAdded DESC, title COLLATE NOCASE ASC, id ASC");

    fun orderByFragment(): String? = fragment

    companion object {
        val DEFAULT: PlaylistDetailSort = SAVED_ORDER

        fun fromStoredValue(value: String?): PlaylistDetailSort =
            entries.firstOrNull { it.storedValue.equals(value?.trim(), ignoreCase = true) } ?: DEFAULT
    }
}

private const val NAME_ASC_FRAGMENT = "name COLLATE NOCASE ASC"
