package com.nexus.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoEqProfileParserTest {
    @Test
    fun parsesGraphicEqProfiles() {
        val profile = AutoEqProfileParser.parse(
            "GraphicEQ: 20 1.0; 100 3.0; 1000 -2.0",
            "Headphone profile"
        )
        assertNotNull(profile)
        assertEquals("Headphone profile", profile!!.name)
        assertEquals(3, profile.graphicPoints.size)
        val gains = AutoEqProfileParser.gainsForFrequencies(profile, listOf(20.0, 100.0, 1000.0))
        assertEquals(100f, gains[0], 0.1f)
        assertEquals(300f, gains[1], 0.1f)
        assertEquals(-200f, gains[2], 0.1f)
    }

    @Test
    fun parsesParametricPeakingFilters() {
        val profile = AutoEqProfileParser.parse(
            "Filter 1: ON PK Fc 100 Hz Gain 3 dB Q 1.2\n" +
                "Filter 2: ON PK Fc 1000 Hz Gain -2 dB Q 0.8"
        )
        assertNotNull(profile)
        assertEquals(2, profile!!.peakingFilters.size)
        val gains = AutoEqProfileParser.gainsForFrequencies(profile, listOf(100.0, 1000.0))
        assertTrue(gains[0] > 250f)
        assertTrue(gains[1] < -150f)
    }

    @Test
    fun rejectsUnknownProfileFormats() {
        assertEquals(null, AutoEqProfileParser.parse("This is not an AutoEQ profile"))
    }
}
