package com.nexus.music

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class AutoEqPoint(val frequencyHz: Double, val gainDb: Double)

data class AutoEqProfile(
    val name: String,
    val graphicPoints: List<AutoEqPoint>,
    val peakingFilters: List<AutoEqPeakingFilter>
)

data class AutoEqPeakingFilter(
    val frequencyHz: Double,
    val gainDb: Double,
    val q: Double
)

object AutoEqProfileParser {
    private val pointPattern = Regex("""([0-9]+(?:\.[0-9]+)?)\s+(-?[0-9]+(?:\.[0-9]+)?)""")
    private val filterPattern = Regex(
        """(?i)Filter\s+\d+\s*:\s*ON\s+PK\s+Fc\s+([0-9]+(?:\.[0-9]+)?)\s*Hz\s+Gain\s+(-?[0-9]+(?:\.[0-9]+)?)\s*dB\s+Q\s+([0-9]+(?:\.[0-9]+)?)"""
    )

    fun parse(text: String, name: String = "Perfil AutoEQ"): AutoEqProfile? {
        val graphicLine = Regex("""(?im)^\s*GraphicEQ\s*:\s*(.+)$""").find(text)?.groupValues?.get(1)
        val points = graphicLine?.let { line ->
            pointPattern.findAll(line.replace(';', ' ')).mapNotNull { match ->
                val frequency = match.groupValues[1].toDoubleOrNull() ?: return@mapNotNull null
                val gain = match.groupValues[2].toDoubleOrNull() ?: return@mapNotNull null
                if (frequency > 0.0) AutoEqPoint(frequency, gain) else null
            }.sortedBy { it.frequencyHz }.toList()
        }.orEmpty()
        if (points.size >= 2) return AutoEqProfile(name, points, emptyList())

        val filters = filterPattern.findAll(text).mapNotNull { match ->
            val frequency = match.groupValues[1].toDoubleOrNull() ?: return@mapNotNull null
            val gain = match.groupValues[2].toDoubleOrNull() ?: return@mapNotNull null
            val q = match.groupValues[3].toDoubleOrNull() ?: return@mapNotNull null
            if (frequency > 0.0 && q > 0.0) AutoEqPeakingFilter(frequency, gain, q) else null
        }.toList()
        return filters.takeIf { it.isNotEmpty() }?.let { AutoEqProfile(name, emptyList(), it) }
    }

    fun gainsForFrequencies(profile: AutoEqProfile, frequenciesHz: List<Double>): List<Float> =
        frequenciesHz.map { frequency ->
            val db = if (profile.graphicPoints.isNotEmpty()) {
                interpolate(profile.graphicPoints, frequency)
            } else {
                profile.peakingFilters.sumOf { filter -> peakingGainAt(filter, frequency) }
            }
            (db * 100.0).toFloat()
        }

    private fun interpolate(points: List<AutoEqPoint>, frequency: Double): Double {
        if (frequency <= points.first().frequencyHz) return points.first().gainDb
        if (frequency >= points.last().frequencyHz) return points.last().gainDb
        val upperIndex = points.indexOfFirst { it.frequencyHz >= frequency }.coerceAtLeast(1)
        val lower = points[upperIndex - 1]
        val upper = points[upperIndex]
        val fraction = (ln(frequency) - ln(lower.frequencyHz)) /
            (ln(upper.frequencyHz) - ln(lower.frequencyHz)).coerceAtLeast(1e-9)
        return lower.gainDb + (upper.gainDb - lower.gainDb) * fraction
    }

    private fun peakingGainAt(filter: AutoEqPeakingFilter, frequency: Double): Double {
        val sampleRate = 48_000.0
        val omega = 2.0 * PI * filter.frequencyHz / sampleRate
        val alpha = sin(omega) / (2.0 * filter.q)
        val a = 10.0.pow(filter.gainDb / 40.0)
        val cosine = cos(omega)
        val b0 = 1.0 + alpha * a
        val b1 = -2.0 * cosine
        val b2 = 1.0 - alpha * a
        val a0 = 1.0 + alpha / a
        val a1 = -2.0 * cosine
        val a2 = 1.0 - alpha / a
        val w = 2.0 * PI * frequency / sampleRate
        val c1 = cos(w)
        val s1 = sin(w)
        val c2 = cos(2.0 * w)
        val s2 = sin(2.0 * w)
        val numeratorReal = b0 + b1 * c1 + b2 * c2
        val numeratorImaginary = b1 * s1 + b2 * s2
        val denominatorReal = a0 + a1 * c1 + a2 * c2
        val denominatorImaginary = a1 * s1 + a2 * s2
        val numeratorMagnitude = sqrt(numeratorReal * numeratorReal + numeratorImaginary * numeratorImaginary)
        val denominatorMagnitude = sqrt(denominatorReal * denominatorReal + denominatorImaginary * denominatorImaginary)
            .coerceAtLeast(1e-9)
        return 20.0 * log10((numeratorMagnitude / denominatorMagnitude).coerceAtLeast(1e-9))
    }
}
