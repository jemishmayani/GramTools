package com.insula.gramtools.core.export

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/** The two ways phones film in HDR: HLG (most phones, and iPhones), and PQ (HDR10 and HDR10+). */
internal enum class HdrCurve {
    HLG, PQ;

    companion object {
        // MediaFormat's numbers for COLOR_TRANSFER_*.
        private const val SDR = 3
        private const val ST2084 = 6
        private const val HLG_TRANSFER = 7

        fun of(transfer: Int?): HdrCurve? = when (transfer) {
            HLG_TRANSFER -> HLG
            ST2084 -> PQ
            else -> null
        }

        /**
         * The HDR a decoder's pictures still have. [filmed] is the clip's own transfer and [given] the
         * decoder's, where either says; [converts] is true when the decoder has agreed to give
         * ordinary colours. Asking isn't enough: many phones ignore the question, and their pictures
         * look pale when they're drawn as they are.
         */
        fun left(filmed: Int?, given: Int?, converts: Boolean): HdrCurve? = when {
            converts || given == SDR -> null
            else -> of(given) ?: of(filmed)
        }
    }
}

/**
 * Turns HDR pixels (BT.2020, [curve]) into the ordinary colours the design is drawn in. HDR keeps
 * ordinary white at 203 nits and leaves the room above it for lamps and sky. Everything up to a
 * bright grey comes out as an ordinary video of the same scene would show it; brighter parts are
 * eased together below full white, all three colours alike, so they keep their hue.
 */
internal class HdrToSdr(private val curve: HdrCurve) {
    /** Signal to light: for HLG the scene's (0..1), for PQ the screen's, in ordinary whites. */
    private val light = FloatArray(STEPS + 1) { i ->
        val s = i / STEPS.toDouble()
        when (curve) {
            HdrCurve.HLG -> if (s <= 0.5) s * s / 3.0 else (exp((s - C) / A) + B) / 12.0
            HdrCurve.PQ -> {
                val p = s.pow(1 / M2)
                (max(p - C1, 0.0) / (C2 - C3 * p)).pow(1 / M1) * 10_000.0 / WHITE_NITS
            }
        }.toFloat()
    }

    /** HLG's own step from the scene to a 1000-nit screen, by the square root of the brightness. */
    private val screen = FloatArray(STEPS + 1) { i -> ((i / STEPS.toDouble()).pow(2 * 0.2) * PEAK_NITS / WHITE_NITS).toFloat() }

    /** Light to an ordinary (sRGB) signal, 0..255. */
    private val signal = IntArray(FINE + 1) { i ->
        val l = i / FINE.toDouble()
        val s = if (l <= 0.0031308) l * 12.92 else 1.055 * l.pow(1 / 2.4) - 0.055
        (s * 255.0 + 0.5).toInt().coerceIn(0, 255)
    }

    /** One pixel, from [red], [green], [blue] signals (0..1). */
    fun argb(red: Float, green: Float, blue: Float): Int {
        var r = lit(red)
        var g = lit(green)
        var b = lit(blue)
        if (curve == HdrCurve.HLG) {
            val y = 0.2627f * r + 0.6780f * g + 0.0593f * b
            val k = screen[(sqrt(y) * STEPS + 0.5f).toInt().coerceIn(0, STEPS)]
            r *= k
            g *= k
            b *= k
        }
        // BT.2020's colours in BT.709's: without this they look washed out.
        val r7 = max(1.660491f * r - 0.587641f * g - 0.072850f * b, 0f)
        val g7 = max(-0.124550f * r + 1.132900f * g - 0.008349f * b, 0f)
        val b7 = max(-0.018151f * r - 0.100579f * g + 1.118730f * b, 0f)
        val top = max(r7, max(g7, b7))
        val k = if (top <= KNEE) FINE.toFloat() else (KNEE + (top - KNEE) / (1f + (top - KNEE) * EASE)) / top * FINE
        return (0xFF shl 24) or (signal(r7 * k) shl 16) or (signal(g7 * k) shl 8) or signal(b7 * k)
    }

    private fun lit(s: Float): Float = light[(s * STEPS + 0.5f).toInt().coerceIn(0, STEPS)]

    private fun signal(l: Float): Int = signal[min((l + 0.5f).toInt(), FINE)]

    private companion object {
        const val STEPS = 4096
        const val FINE = 16384

        /** Ordinary white, and the brightest a phone's HDR goes (brighter counts as that). */
        const val WHITE_NITS = 203.0
        const val PEAK_NITS = 1000.0

        /** Up to here (in light; about four fifths of the way to white as a signal) nothing changes; the brightest lands on white. */
        const val KNEE = 0.6f
        val EASE = (1.0 / (1.0 - KNEE) - 1.0 / (PEAK_NITS / WHITE_NITS - KNEE)).toFloat()

        // BT.2100's constants for HLG and PQ.
        const val A = 0.17883277
        const val B = 0.28466892
        const val C = 0.55991073
        const val M1 = 0.1593017578125
        const val M2 = 78.84375
        const val C1 = 0.8359375
        const val C2 = 18.8515625
        const val C3 = 18.6875
    }
}
