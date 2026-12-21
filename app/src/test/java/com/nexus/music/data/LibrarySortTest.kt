package com.nexus.music.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibrarySortTest {
    @Test
    fun defaultsAreTheCurrentOrders() {
        assertEquals(TrackSort.TITLE_ASC, TrackSort.DEFAULT)
        assertEquals(GroupSort.NAME_ASC, GroupSort.DEFAULT)
        assertEquals(YearGroupSort.YEAR_DESC, YearGroupSort.DEFAULT)
        assertEquals(PlaylistSort.INSERTION, PlaylistSort.DEFAULT)
        assertEquals(PlaylistDetailSort.SAVED_ORDER, PlaylistDetailSort.DEFAULT)
        assertTrue(YearGroupSort.YEAR_DESC in YearGroupSort.entries)
        // Current defaults as fragments (year groups: MAX(year) DESC today).
        assertEquals("title COLLATE NOCASE ASC, id ASC", TrackSort.DEFAULT.orderByFragment())
        assertEquals("name COLLATE NOCASE ASC", GroupSort.DEFAULT.orderByFragment())
        assertTrue(YearGroupSort.DEFAULT.orderByFragment()!!.startsWith("MAX(year) DESC"))
        assertNull(PlaylistSort.DEFAULT.orderByFragment())
        assertNull(PlaylistDetailSort.DEFAULT.orderByFragment())
    }

    @Test
    fun invalidOrMissingStoredValuesFallBackToDefault() {
        val invalid = listOf(null, "", " ", "bogus", "title_asc; DROP TABLE music_tracks")
        invalid.forEach { value ->
            assertEquals(TrackSort.DEFAULT, TrackSort.fromStoredValue(value))
            assertEquals(GroupSort.DEFAULT, GroupSort.fromStoredValue(value))
            assertEquals(YearGroupSort.DEFAULT, YearGroupSort.fromStoredValue(value))
            assertEquals(PlaylistSort.DEFAULT, PlaylistSort.fromStoredValue(value))
            assertEquals(PlaylistDetailSort.DEFAULT, PlaylistDetailSort.fromStoredValue(value))
        }
    }

    @Test
    fun storedValuesRoundTripAndAreStableAndDistinct() {
        assertEquals("title_asc", TrackSort.TITLE_ASC.storedValue)
        assertEquals("name_asc", GroupSort.NAME_ASC.storedValue)
        assertEquals("year_desc", YearGroupSort.YEAR_DESC.storedValue)
        assertEquals("insertion", PlaylistSort.INSERTION.storedValue)
        assertEquals("saved_order", PlaylistDetailSort.SAVED_ORDER.storedValue)

        TrackSort.entries.forEach {
            assertEquals(it, TrackSort.fromStoredValue(it.storedValue))
            assertEquals(it, TrackSort.fromStoredValue(" ${it.storedValue.uppercase()} "))
        }
        GroupSort.entries.forEach { assertEquals(it, GroupSort.fromStoredValue(it.storedValue)) }
        YearGroupSort.entries.forEach { assertEquals(it, YearGroupSort.fromStoredValue(it.storedValue)) }
        PlaylistSort.entries.forEach { assertEquals(it, PlaylistSort.fromStoredValue(it.storedValue)) }
        PlaylistDetailSort.entries.forEach {
            assertEquals(it, PlaylistDetailSort.fromStoredValue(it.storedValue))
        }

        listOf(
            TrackSort.entries.map { it.storedValue },
            GroupSort.entries.map { it.storedValue },
            YearGroupSort.entries.map { it.storedValue },
            PlaylistSort.entries.map { it.storedValue },
            PlaylistDetailSort.entries.map { it.storedValue }
        ).forEach { values ->
            assertTrue(values.all { it.isNotBlank() })
            assertEquals(values.size, values.toSet().size)
        }
    }

    @Test
    fun trackFragmentsCarryColumnDirectionAndDeterministicTieBreak() {
        assertEquals("title COLLATE NOCASE ASC, id ASC", TrackSort.TITLE_ASC.orderByFragment())
        assertTrue(TrackSort.TITLE_DESC.orderByFragment()!!.startsWith("title COLLATE NOCASE DESC"))
        assertTrue(TrackSort.ARTIST.orderByFragment()!!.startsWith("artist COLLATE NOCASE ASC"))
        assertTrue(TrackSort.ALBUM.orderByFragment()!!.startsWith("album COLLATE NOCASE ASC"))
        assertTrue(TrackSort.YEAR_DESC.orderByFragment()!!.startsWith("year DESC"))
        assertTrue(TrackSort.YEAR_ASC.orderByFragment()!!.startsWith("year ASC"))
        assertTrue(TrackSort.RECENT.orderByFragment()!!.startsWith("dateAdded DESC"))
        assertTrue(TrackSort.OLDEST.orderByFragment()!!.startsWith("dateAdded ASC"))
        assertTrue(TrackSort.DURATION_ASC.orderByFragment()!!.startsWith("duration ASC"))
        assertTrue(TrackSort.DURATION_DESC.orderByFragment()!!.startsWith("duration DESC"))

        TrackSort.entries.forEach { sort ->
            val fragment = sort.orderByFragment()!!
            assertTrue("$sort: $fragment", fragment.endsWith(", id ASC"))
            assertTrue("$sort: $fragment", ";" !in fragment)
        }
        // Primary non-title sorts end in the full title+id tie-break.
        listOf(
            TrackSort.ARTIST, TrackSort.ALBUM, TrackSort.YEAR_DESC, TrackSort.YEAR_ASC,
            TrackSort.RECENT, TrackSort.OLDEST, TrackSort.DURATION_ASC, TrackSort.DURATION_DESC
        ).forEach { sort ->
            assertTrue(sort.orderByFragment()!!.endsWith("title COLLATE NOCASE ASC, id ASC"))
        }
    }

    @Test
    fun groupFragmentsUseNameAndTrackCountAliasesWithNameTieBreak() {
        assertEquals("name COLLATE NOCASE ASC", GroupSort.NAME_ASC.orderByFragment())
        assertEquals("name COLLATE NOCASE DESC", GroupSort.NAME_DESC.orderByFragment())
        assertTrue(GroupSort.COUNT_DESC.orderByFragment()!!.startsWith("trackCount DESC"))
        assertTrue(GroupSort.COUNT_ASC.orderByFragment()!!.startsWith("trackCount ASC"))
        GroupSort.entries.forEach { assertTrue(";" !in it.orderByFragment()!!) }
    }

    @Test
    fun yearGroupFragmentsExpressMaxYearOrdering() {
        assertTrue(YearGroupSort.YEAR_DESC.orderByFragment()!!.startsWith("MAX(year) DESC"))
        assertTrue(YearGroupSort.YEAR_DESC.orderByFragment()!!.endsWith("name COLLATE NOCASE ASC"))
        assertTrue(YearGroupSort.YEAR_ASC.orderByFragment()!!.startsWith("MAX(year) ASC"))
        assertEquals(GroupSort.NAME_ASC.orderByFragment(), YearGroupSort.NAME_ASC.orderByFragment())
        assertEquals(GroupSort.COUNT_DESC.orderByFragment(), YearGroupSort.COUNT_DESC.orderByFragment())
    }

    @Test
    fun playlistFragmentsHaveNoOrderForInsertion() {
        assertNull(PlaylistSort.INSERTION.orderByFragment())
        assertTrue(PlaylistSort.NAME_ASC.orderByFragment()!!.startsWith("name COLLATE NOCASE ASC"))
        assertTrue(PlaylistSort.NAME_DESC.orderByFragment()!!.startsWith("name COLLATE NOCASE DESC"))
        assertTrue(PlaylistSort.COUNT_DESC.orderByFragment()!!.startsWith("trackCount DESC"))
        assertTrue(PlaylistSort.COUNT_ASC.orderByFragment()!!.endsWith("name COLLATE NOCASE ASC"))
    }

    @Test
    fun playlistDetailFragmentsHaveNoOrderWhenSaved() {
        assertNull(PlaylistDetailSort.SAVED_ORDER.orderByFragment())
        assertTrue(PlaylistDetailSort.TITLE.orderByFragment()!!.startsWith("title COLLATE NOCASE ASC"))
        assertTrue(PlaylistDetailSort.ARTIST.orderByFragment()!!.startsWith("artist COLLATE NOCASE ASC"))
        assertTrue(PlaylistDetailSort.ALBUM.orderByFragment()!!.startsWith("album COLLATE NOCASE ASC"))
        assertTrue(PlaylistDetailSort.YEAR.orderByFragment()!!.startsWith("year DESC"))
        assertTrue(PlaylistDetailSort.DURATION.orderByFragment()!!.startsWith("duration ASC"))
        assertTrue(PlaylistDetailSort.DATE_ADDED.orderByFragment()!!.startsWith("dateAdded DESC"))
        PlaylistDetailSort.entries.forEach { sort ->
            sort.orderByFragment()?.let { fragment ->
                assertTrue("$sort: $fragment", fragment.endsWith("title COLLATE NOCASE ASC, id ASC"))
                assertTrue("$sort: $fragment", ";" !in fragment)
            }
        }
    }
}
