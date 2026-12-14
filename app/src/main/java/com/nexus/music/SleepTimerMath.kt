package com.nexus.music

/**
 * Pure sleep-timer math over an epoch-ms deadline. `now` is injected so the
 * behavior is deterministic in tests; a deadline <= 0 means "no timer".
 */
internal object SleepTimerMath {

    fun minutesToMs(minutes: Int): Long = minutes.coerceAtLeast(0).toLong() * 60_000L

    fun remainingMs(deadlineMs: Long, nowMs: Long): Long {
        if (deadlineMs <= 0L) return 0L
        return (deadlineMs - nowMs).coerceAtLeast(0L)
    }

    fun isExpired(deadlineMs: Long, nowMs: Long): Boolean =
        deadlineMs > 0L && nowMs >= deadlineMs

    fun formatRemaining(remainingMs: Long): String = when {
        remainingMs <= 0L -> "0 min"
        remainingMs < 60_000L -> "menos de 1 min"
        else -> "${(remainingMs + 59_999L) / 60_000L} min"
    }
}
