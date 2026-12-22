package com.insula.gramtools.core.export

import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Video pictures keep their colours, sharpness and the right way up when they're made smaller for an export. */
class YuvScaleTest {
    /** A decoded picture of [w] × [h] whose pixel at x, y is [rgb], laid out the way phones' decoders do. */
    private class Picture(
        val w: Int, val h: Int, kr: Double = 0.2126, kb: Double = 0.0722, full: Boolean = false,
        /** Colour planes woven together (as most phones give them), or 10-bit samples in two bytes. */
        val woven: Boolean = false, val tenBit: Boolean = false, val pad: Int = 0, rgb: (Int, Int) -> Int,
    ) {
        private val unit = if (tenBit) 2 else 1
        private val cw = (w + 1) / 2
        private val ch = (h + 1) / 2
        private val yStride = (w + pad) * unit
        private val cStep = (if (woven || tenBit) 2 else 1) * unit
        private val cStride = cw * cStep + pad
        private val y = ByteBuffer.allocateDirect(yStride * h)
        private val u = ByteBuffer.allocateDirect(cStride * ch + 8)
        private val v = ByteBuffer.allocateDirect(cStride * ch + 8)

        init {
            val yMul = if (full) 1.0 else 219 / 255.0
            val cMul = if (full) 1.0 else 224 / 255.0
            val yOff = if (full) 0 else 16
            fun luma(c: Int) = kr * (c shr 16 and 255) + (1 - kr - kb) * (c shr 8 and 255) + kb * (c and 255)
            fun put(b: ByteBuffer, at: Int, value: Double) {
                val s = value.roundToInt().coerceIn(0, 255)
                if (tenBit) { b.put(at, 0x40); b.put(at + 1, s.toByte()) } else b.put(at, s.toByte())
            }
            for (j in 0 until h) for (i in 0 until w) put(y, j * yStride + i * unit, yOff + luma(rgb(i, j)) * yMul)
            for (j in 0 until ch) for (i in 0 until cw) {
                val c = rgb(i * 2, j * 2)
                put(u, j * cStride + i * cStep, 128 + ((c and 255) - luma(c)) / (2 * (1 - kb)) * cMul)
                put(v, j * cStride + i * cStep, 128 + ((c shr 16 and 255) - luma(c)) / (2 * (1 - kr)) * cMul)
            }
        }

        private val high = if (tenBit) 1 else 0
        fun planes(left: Int = 0, top: Int = 0, width: Int = w, height: Int = h) = Triple(
            YuvPlane(y, yStride, unit, high, left, top, width, height),
            YuvPlane(u, cStride, cStep, high, left / 2, top / 2, (width + 1) / 2, (height + 1) / 2),
            YuvPlane(v, cStride, cStep, high, left / 2, top / 2, (width + 1) / 2, (height + 1) / 2),
        )
    }

    private fun Picture.shrunk(outW: Int, outH: Int, rotation: Int = 0, colours: YuvColours = HD): IntArray =
        planes().let { (y, u, v) -> YuvScale(outW, outH, rotation, colours).convert(y, u, v) }

    private fun assertNear(want: Int, got: Int, by: Int, what: String) {
        assertEquals(0xFF, got ushr 24, what)
        for (s in listOf(16, 8, 0)) assertTrue(abs((want shr s and 255) - (got shr s and 255)) <= by, "$what: wanted ${want.toString(16)}, got ${got.toUInt().toString(16)}")
    }

    private val skin = 0xE0AC90
    private val colours = listOf(0xFFFFFF, 0x000000, 0x808080, skin, 0xC81E28, 0x3C8C32, 0x148C96)

    @Test
    fun everyColourStandardComesBackAsFilmed() {
        val standards = listOf(Triple(1, 0.2126, 0.0722), Triple(4, 0.299, 0.114), Triple(2, 0.299, 0.114), Triple(6, 0.2627, 0.0593))
        for ((id, kr, kb) in standards) for (full in listOf(false, true)) for (c in colours) {
            val out = Picture(64, 48, kr, kb, full) { _, _ -> c }.shrunk(32, 24, colours = YuvColours.of(id, if (full) 1 else 2, 64, 48))
            out.forEach { assertNear(c, it, 3, "standard $id, full $full") }
        }
    }

    @Test
    fun aClipThatDoesntSayIsTakenAsPlayersDo() {
        fun red(c: YuvColours) = c.rv
        assertEquals(red(YuvColours.of(1, 2, 0, 0)), red(YuvColours.of(null, null, 1920, 1080)), "HD is BT.709")
        assertEquals(red(YuvColours.of(1, 2, 0, 0)), red(YuvColours.of(0, 0, 1080, 1920)))
        assertEquals(red(YuvColours.of(4, 2, 0, 0)), red(YuvColours.of(null, null, 640, 480)), "smaller is BT.601")
        assertEquals(0f, YuvColours.of(1, 1, 0, 0).yOffset)
    }

    @Test
    fun everyLayoutReadsTheSame() {
        for (p in listOf(
            Picture(66, 50, pad = 14) { _, _ -> skin },
            Picture(66, 50, woven = true) { _, _ -> skin },
            Picture(66, 50, tenBit = true, pad = 6) { _, _ -> skin },
            Picture(65, 49) { _, _ -> skin },
        )) p.shrunk(33, 25).forEach { assertNear(skin, it, 3, "a layout") }
    }

    @Test
    fun fineDetailIsAveragedNotSkipped() {
        // One-pixel stripes: picking single pixels gave all black or all white.
        val stripes = Picture(120, 120) { x, _ -> if (x % 2 == 0) 0xFFFFFF else 0 }
        stripes.shrunk(60, 60).forEach { assertNear(0x808080, it, 2, "half size") }
        // Not a whole number of pixels each: still even, no brighter or darker bands.
        val rows = Picture(100, 90) { _, y -> if (y % 2 == 0) 0xC0C0C0 else 0x404040 }
        rows.shrunk(40, 36).forEach { assertNear(0x808080, it, 14, "two fifths") }
    }

    @Test
    fun atItsOwnSizeNothingChanges() {
        val p = Picture(16, 16) { x, y -> (x * 16 + y) * 0x010101 }
        p.shrunk(16, 16).forEachIndexed { i, c -> assertNear((i % 16 * 16 + i / 16) * 0x010101, c, 2, "pixel $i") }
    }

    @Test
    fun sidewaysClipsComeOutUpright() {
        val corners = listOf(0xC81E28, 0x3C8C32, 0x1E28C8, 0xE0E0E0) // top left, top right, bottom left, bottom right
        val p = Picture(80, 40) { x, y -> corners[(if (x < 40) 0 else 1) + (if (y < 20) 0 else 2)] }
        fun corner(out: IntArray, w: Int, h: Int) = listOf(out[w * 2 + 2], out[w * 2 + w - 3], out[w * (h - 3) + 2], out[w * (h - 3) + w - 3])
        // Turning clockwise by the clip's rotation puts it upright.
        val upright = mapOf(0 to listOf(0, 1, 2, 3), 90 to listOf(2, 0, 3, 1), 180 to listOf(3, 2, 1, 0), 270 to listOf(1, 3, 0, 2))
        for ((rotation, order) in upright) {
            val (w, h) = if (rotation % 180 == 0) 40 to 20 else 20 to 40
            corner(p.shrunk(w, h, rotation), w, h).forEachIndexed { i, c -> assertNear(corners[order[i]], c, 4, "$rotation degrees, corner $i") }
        }
    }

    @Test
    fun onlyThePicturePartOfTheBufferIsUsed() {
        // Decoders pad pictures (1080 rows come as 1088); the padding must never bleed in.
        val p = Picture(64, 64) { x, y -> if (x < 48 && y < 32) skin else 0x00FF00 }
        val (y, u, v) = p.planes(0, 0, 48, 32)
        YuvScale(24, 16, 0, HD).convert(y, u, v).forEach { assertNear(skin, it, 3, "cropped") }
        val q = Picture(64, 64) { x, yy -> if (x >= 16 && yy >= 32) skin else 0x00FF00 }
        val (a, b, c) = q.planes(16, 32, 48, 32)
        YuvScale(24, 16, 0, HD).convert(a, b, c).forEach { assertNear(skin, it, 3, "offset crop") }
    }

    @Test
    fun oneScalerServesEveryFrame() {
        val s = YuvScale(20, 20, 0, HD)
        for (c in colours) Picture(50, 50) { _, _ -> c }.planes().let { (y, u, v) -> s.convert(y, u, v) }.forEach { assertNear(c, it, 3, "next frame") }
    }

    private companion object {
        val HD = YuvColours.of(1, 2, 1920, 1080)
    }
}
