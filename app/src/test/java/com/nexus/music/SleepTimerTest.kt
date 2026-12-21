package com.nexus.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepTimerTest {
    @Test
    fun remainingNeverGoesNegative() {
        assertEquals(0L, SleepTimerMath.remainingMs(deadlineMs = 1_000L, nowMs = 5_000L))
        assertEquals(4_000L, SleepTimerMath.remainingMs(deadlineMs = 5_000L, nowMs = 1_000L))
    }

    @Test
    fun deadlineZeroOrNegativeIsInactiveNotExpired() {
        assertEquals(0L, SleepTimerMath.remainingMs(deadlineMs = 0L, nowMs = 1_000L))
        assertEquals(0L, SleepTimerMath.remainingMs(deadlineMs = -10L, nowMs = 1_000L))
        assertFalse(SleepTimerMath.isExpired(deadlineMs = 0L, nowMs = 1_000L))
        assertFalse(SleepTimerMath.isExpired(deadlineMs = -10L, nowMs = 1_000L))
    }

    @Test
    fun expiryBoundaryNowEqualsDeadlineIsExpired() {
        assertTrue(SleepTimerMath.isExpired(deadlineMs = 5_000L, nowMs = 5_000L))
        assertTrue(SleepTimerMath.isExpired(deadlineMs = 5_000L, nowMs = 5_001L))
        assertFalse(SleepTimerMath.isExpired(deadlineMs = 5_000L, nowMs = 4_999L))
    }

    @Test
    fun minutesConversionClampsNegativesToZero() {
        assertEquals(300_000L, SleepTimerMath.minutesToMs(5))
        assertEquals(0L, SleepTimerMath.minutesToMs(0))
        assertEquals(0L, SleepTimerMath.minutesToMs(-3))
    }

    @Test
    fun formatRemainingUsesCeilingMinutes() {
        assertEquals("menos de 1 min", SleepTimerMath.formatRemaining(59_000L))
        assertEquals("1 min", SleepTimerMath.formatRemaining(60_000L))
        assertEquals("2 min", SleepTimerMath.formatRemaining(61_000L))
        assertEquals("2 min", SleepTimerMath.formatRemaining(119_999L))
        assertEquals("2 min", SleepTimerMath.formatRemaining(120_000L))
    }

    @Test
    fun formatRemainingHandlesZeroAndNegative() {
        assertEquals("0 min", SleepTimerMath.formatRemaining(0L))
        assertEquals("0 min", SleepTimerMath.formatRemaining(-1L))
    }
}
