package com.insula.gramtools.core.render

import android.graphics.Bitmap
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class PaletteTest {
    @Test
    fun findsTheMainColorsMostProminentFirst() {
        // 70% teal, 30% orange.
        val bmp = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888).apply {
            for (x in 0 until 100) for (y in 0 until 100) setPixel(x, y, if (x < 70) 0xFF0F766E.toInt() else 0xFFF97316.toInt())
        }
        val colors = Palette.dominant(bmp)
        assertEquals(2, colors.size)
        assertEquals(0xFF0F766E.toInt(), colors[0])
        assertEquals(0xFFF97316.toInt(), colors[1])
    }

    @Test
    fun mergeDropsNearDuplicates() {
        val merged = Palette.merge(listOf(listOf(0xFF102030.toInt(), 0xFF112131.toInt()), listOf(0xFFFFFFFF.toInt())))
        assertEquals(listOf(0xFF102030.toInt(), 0xFFFFFFFF.toInt()), merged)
        assertTrue(Palette.merge(List(20) { listOf(it * 0x0C0C0C) }).size <= 12)
    }
}
