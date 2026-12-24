package com.insula.gramtools.core.export

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** HDR clips come out in the colours an ordinary video of the same scene has. */
class HdrColoursTest {
    private fun linear(c: Int): Double = (c / 255.0).let { if (it <= 0.04045) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }

    /** The HDR signals (0..1) a phone would record for a thing of ordinary colour [rgb], [times] as bright. */
    private fun filmed(curve: HdrCurve, rgb: Int, times: Double = 1.0): List<Double> {
        val (r, g, b) = listOf(16, 8, 0).map { linear(rgb shr it and 255) * times }
        val wide = listOf(
            0.627404 * r + 0.329283 * g + 0.043313 * b,
            0.069097 * r + 0.919540 * g + 0.011362 * b,
            0.016391 * r + 0.088013 * g + 0.895595 * b,
        )
        val nits = wide.map { it * 203.0 }
        return when (curve) {
            HdrCurve.PQ -> nits.map { n ->
                val p = (n / 10_000.0).pow(0.1593017578125)
                ((0.8359375 + 18.8515625 * p) / (1 + 18.6875 * p)).pow(78.84375)
            }
            HdrCurve.HLG -> {
                val f = nits.map { it / 1000.0 }
                val y = 0.2627 * f[0] + 0.6780 * f[1] + 0.0593 * f[2]
                f.map { c ->
                    val e = if (y == 0.0) 0.0 else c * y.pow(-0.2 / 1.2)
                    if (e <= 1 / 12.0) sqrt(3 * e) else 0.17883277 * ln(12 * e - 0.28466892) + 0.55991073
                }
            }
        }
    }

    private fun HdrToSdr.of(s: List<Double>) = argb(s[0].toFloat(), s[1].toFloat(), s[2].toFloat())

    private fun assertNear(want: Int, got: Int, by: Int, what: String) {
        assertEquals(0xFF, got ushr 24, what)
        for (s in listOf(16, 8, 0)) assertTrue(abs((want shr s and 255) - (got shr s and 255)) <= by, "$what: wanted ${want.toString(16)}, got ${got.toUInt().toString(16)}")
    }

    private val everyday = listOf(0x000000, 0x101010, 0x303030, 0x808080, 0xC0C0C0, 0xC89880, 0xC81E28, 0x3C8C32, 0x148C96, 0x2850B4)

    @Test
    fun everydayColoursAreAsInAnOrdinaryVideo() {
        for (curve in HdrCurve.entries) for (c in everyday) assertNear(c, HdrToSdr(curve).of(filmed(curve, c)), 2, "$curve")
    }

    @Test
    fun whatWasPaleBeforeIsntNow() {
        // The same signals drawn as they are, which is what a design showed until now.
        val s = filmed(HdrCurve.HLG, 0xC81E28).map { (it * 255).toInt() }
        assertTrue(s.max() - s.min() < 120, "HLG as filmed is washed out: $s")
        val got = HdrToSdr(HdrCurve.HLG).of(filmed(HdrCurve.HLG, 0xC81E28))
        assertTrue((got shr 16 and 255) - (got and 255) > 155)
    }

    @Test
    fun brightPartsKeepTheirShapeBelowWhite() {
        for (curve in HdrCurve.entries) {
            val to = HdrToSdr(curve)
            val steps = listOf(0.4, 0.6, 0.8, 1.0, 1.5, 2.0, 3.0, 4.0, 4.9).map { to.of(filmed(curve, 0xFFFFFF, it)) and 255 }
            steps.zipWithNext { a, b -> assertTrue(b > a, "$curve: $steps") }
            assertTrue(steps[3] in 225..245, "$curve: white paper is $steps")
            assertTrue(steps.last() >= 253, "$curve: the brightest is white: $steps")
            // A lamp keeps its colour instead of turning white.
            val lamp = to.of(filmed(curve, 0xFF9030, 3.0))
            assertTrue((lamp shr 16 and 255) > (lamp shr 8 and 255) + 40 && (lamp shr 8 and 255) > (lamp and 255) + 40, "$curve: ${lamp.toUInt().toString(16)}")
        }
    }

    @Test
    fun aPhoneThatConvertsIsLeftAlone() {
        assertNull(HdrCurve.left(7, 7, converts = true), "it agreed")
        assertNull(HdrCurve.left(7, 3, converts = false), "its pictures say ordinary")
        assertNull(HdrCurve.left(3, 3, converts = false), "an ordinary clip")
        assertNull(HdrCurve.left(null, null, converts = false), "a clip that says nothing")
        assertEquals(HdrCurve.HLG, HdrCurve.left(7, 7, converts = false), "asked, and ignored")
        assertEquals(HdrCurve.PQ, HdrCurve.left(6, null, converts = false))
        assertEquals(HdrCurve.HLG, HdrCurve.left(null, 7, converts = false), "only the decoder knows")
    }

    @Test
    fun hdrPicturesComeOutOrdinaryWhenResized() {
        assertEquals(YuvColours.of(6, 2, 0, 0).rv, YuvColours.of(null, 2, 1920, 1080, HdrCurve.HLG).rv, "HDR is BT.2020")
        for (curve in HdrCurve.entries) for (c in everyday) {
            val s = filmed(curve, c)
            val y = 0.2627 * s[0] + 0.6780 * s[1] + 0.0593 * s[2]
            // Ten bits in two bytes, as phones' decoders give them.
            fun plane(v: Double, w: Int, h: Int) = java.nio.ByteBuffer.allocateDirect(w * h * 2).also { b ->
                val ten = Math.round(v * 4).toInt() shl 6
                repeat(w * h) { b.put(it * 2, (ten and 0xFF).toByte()); b.put(it * 2 + 1, (ten shr 8).toByte()) }
            }.let { YuvPlane(it, w * 2, 2, 1, 0, 0, w, h) }
            val out = YuvScale(20, 10, 0, YuvColours.of(6, 2, 64, 32, curve)).convert(
                plane(16 + y * 219, 64, 32),
                plane(128 + (s[2] - y) / 1.8814 * 224, 32, 16),
                plane(128 + (s[0] - y) / 1.4746 * 224, 32, 16),
            )
            out.forEach { assertNear(c, it, 4, "$curve ${c.toString(16)}") }
        }
    }
}
