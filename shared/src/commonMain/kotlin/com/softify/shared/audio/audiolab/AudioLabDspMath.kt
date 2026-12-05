package com.softify.shared.audio.audiolab

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * RBJ Audio EQ Cookbook biquad calculator shared by the UI response curve
 * and the real-time 10-band / parametric DSP mapper.
 */
object BiquadMath {
    const val Stride = 5
    const val MaxGainDb = 12.0

    fun coefficients(band: ParametricEQBand, sampleRate: Int, out: DoubleArray, offset: Int = 0) {
        val nyquistSafe = band.frequency.coerceIn(10.0, sampleRate * 0.49)
        val omega = 2.0 * PI * nyquistSafe / sampleRate
        val sinW = sin(omega)
        val cosW = cos(omega)
        val q = band.q.coerceIn(0.05, 30.0)
        val alpha = sinW / (2.0 * q)
        val a = 10.0.pow(band.gain / 40.0)

        val b0: Double
        val b1: Double
        val b2: Double
        val a0: Double
        val a1: Double
        val a2: Double
        when (band.filterType) {
            FilterType.PK -> {
                b0 = 1.0 + alpha * a
                b1 = -2.0 * cosW
                b2 = 1.0 - alpha * a
                a0 = 1.0 + alpha / a
                a1 = -2.0 * cosW
                a2 = 1.0 - alpha / a
            }
            FilterType.LSC -> {
                val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
                b0 = a * ((a + 1.0) - (a - 1.0) * cosW + twoSqrtAAlpha)
                b1 = 2.0 * a * ((a - 1.0) - (a + 1.0) * cosW)
                b2 = a * ((a + 1.0) - (a - 1.0) * cosW - twoSqrtAAlpha)
                a0 = (a + 1.0) + (a - 1.0) * cosW + twoSqrtAAlpha
                a1 = -2.0 * ((a - 1.0) + (a + 1.0) * cosW)
                a2 = (a + 1.0) + (a - 1.0) * cosW - twoSqrtAAlpha
            }
            FilterType.HSC -> {
                val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
                b0 = a * ((a + 1.0) + (a - 1.0) * cosW + twoSqrtAAlpha)
                b1 = -2.0 * a * ((a - 1.0) + (a + 1.0) * cosW)
                b2 = a * ((a + 1.0) + (a - 1.0) * cosW - twoSqrtAAlpha)
                a0 = (a + 1.0) - (a - 1.0) * cosW + twoSqrtAAlpha
                a1 = 2.0 * ((a - 1.0) - (a + 1.0) * cosW)
                a2 = (a + 1.0) - (a - 1.0) * cosW - twoSqrtAAlpha
            }
            FilterType.LPQ -> {
                b0 = (1.0 - cosW) / 2.0
                b1 = 1.0 - cosW
                b2 = (1.0 - cosW) / 2.0
                a0 = 1.0 + alpha
                a1 = -2.0 * cosW
                a2 = 1.0 - alpha
            }
            FilterType.HPQ -> {
                b0 = (1.0 + cosW) / 2.0
                b1 = -(1.0 + cosW)
                b2 = (1.0 + cosW) / 2.0
                a0 = 1.0 + alpha
                a1 = -2.0 * cosW
                a2 = 1.0 - alpha
            }
        }
        out[offset] = b0 / a0
        out[offset + 1] = b1 / a0
        out[offset + 2] = b2 / a0
        out[offset + 3] = a1 / a0
        out[offset + 4] = a2 / a0
    }

    fun magnitudeDb(c: DoubleArray, offset: Int, frequency: Double, sampleRate: Int): Double {
        val w = 2.0 * PI * frequency / sampleRate
        val cos1 = cos(w)
        val cos2 = cos(2.0 * w)
        val b0 = c[offset]
        val b1 = c[offset + 1]
        val b2 = c[offset + 2]
        val a1 = c[offset + 3]
        val a2 = c[offset + 4]
        val num = b0 * b0 + b1 * b1 + b2 * b2 + 2.0 * (b0 * b1 + b1 * b2) * cos1 + 2.0 * b0 * b2 * cos2
        val den = 1.0 + a1 * a1 + a2 * a2 + 2.0 * (a1 + a1 * a2) * cos1 + 2.0 * a2 * cos2
        return 10.0 * log10(max(num, 1e-20) / max(den, 1e-20))
    }

    fun isAudible(band: ParametricEQBand): Boolean = band.enabled && when (band.filterType) {
        FilterType.LPQ, FilterType.HPQ -> true
        else -> abs(band.gain) >= 0.05
    }
}

object AudioLabDspMapper {
    private const val ReferenceSampleRate = 48000

    /**
     * Evaluates the combined magnitude response (in dB) of [bands] across [frequencies].
     */
    fun sampleResponseDb(
        bands: List<ParametricEQBand>,
        frequencies: List<Double>,
        preampDb: Double = 0.0,
    ): DoubleArray {
        val audible = bands.filter(BiquadMath::isAudible)
        val coeff = DoubleArray(audible.size * BiquadMath.Stride)
        audible.forEachIndexed { idx, band ->
            BiquadMath.coefficients(band, ReferenceSampleRate, coeff, idx * BiquadMath.Stride)
        }
        return DoubleArray(frequencies.size) { fIdx ->
            val f = frequencies[fIdx]
            var db = preampDb
            for (bIdx in audible.indices) {
                db += BiquadMath.magnitudeDb(coeff, bIdx * BiquadMath.Stride, f, ReferenceSampleRate)
            }
            db
        }
    }

    /**
     * Converts [EqSettings] (parametric curve + optional AutoEQ correction + auto-preamp)
     * into 10 ISO band gains + effective preamp for the real-time AudioPlayerEngine DSP chain.
     */
    fun toEngine10Band(eq: EqSettings): Pair<DoubleArray, Double> {
        val allBands = buildList {
            addAll(eq.nodes)
            if (eq.correctionEnabled && eq.correction != null) {
                addAll(eq.correction.filters)
            }
        }
        val rawGains = DoubleArray(10) { idx ->
            val nodeGain = eq.nodes.getOrNull(idx)?.takeIf { it.enabled }?.gain ?: 0.0
            val corrGain = if (eq.correctionEnabled) {
                eq.correction?.filters?.getOrNull(idx)?.takeIf { it.enabled }?.gain ?: 0.0
            } else {
                0.0
            }
            (nodeGain + corrGain).coerceIn(-12.0, 12.0)
        }
        val basePreamp = eq.preamp + if (eq.correctionEnabled) (eq.correction?.preamp ?: 0.0) else 0.0
        val maxBoost = rawGains.maxOrNull()?.coerceAtLeast(0.0) ?: 0.0
        val autoHeadroom = if (eq.autoPreamp && maxBoost > 0.5) -maxBoost * 0.65 else 0.0
        val effectivePreamp = (basePreamp + autoHeadroom).coerceIn(-15.0, 12.0)
        return rawGains to effectivePreamp
    }
}
