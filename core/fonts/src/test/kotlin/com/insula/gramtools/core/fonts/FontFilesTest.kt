package com.insula.gramtools.core.fonts

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class FontFilesTest {
    private fun bundled(dir: String) = File("src/main/assets/fonts/$dir").listFiles()!!.first { it.name.endsWith(".ttf") }.readBytes()

    @Test
    fun readsFamilyAndStyleFromRealFonts() {
        val dm = assertNotNull(FontFiles.readNames(bundled("dmsans")))
        assertEquals("DM Sans", dm.family)
        assertFalse(dm.italic)
        val abril = assertNotNull(FontFiles.readNames(bundled("abrilfatface")))
        assertEquals("Abril Fatface", abril.family)
        assertEquals("Regular", abril.style)
        assertEquals(FontFiles.Kind.TRUETYPE, FontFiles.kindOf(bundled("inter")))
    }

    @Test
    fun headerDecidesNotFileName() {
        assertEquals(FontFiles.Kind.OPENTYPE, FontFiles.kindOf(byteArrayOf(0x4F, 0x54, 0x54, 0x4F) + ByteArray(20)))
        // A PNG renamed to .ttf, a font collection, WOFF, and a too-short file are all refused.
        assertNull(FontFiles.kindOf(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) + ByteArray(20)))
        assertNull(FontFiles.kindOf("ttcf".toByteArray() + ByteArray(20)))
        assertNull(FontFiles.kindOf("wOFF".toByteArray() + ByteArray(20)))
        assertNull(FontFiles.kindOf(ByteArray(4)))
    }

    @Test
    fun damagedFontsReturnNullInsteadOfCrashing() {
        val real = bundled("dmsans")
        assertNull(FontFiles.readNames(real.copyOf(40))) // cut off after the header
        assertNull(FontFiles.readNames(byteArrayOf(0, 1, 0, 0) + ByteArray(8) { 0x7F }))
    }
}
