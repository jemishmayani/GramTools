package com.insula.gramtools.core.fonts

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class FontArchivesTest {
    private fun zip(vararg files: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z -> files.forEach { (n, b) -> z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } }
        return out.toByteArray()
    }

    @Test
    fun aSingleFileIsReadAsIs() {
        val bytes = byteArrayOf(0, 1, 0, 0, 9, 9)
        val found = FontArchives.read(ByteArrayInputStream(bytes), "a.ttf")
        assertEquals(1, found.size)
        assertContentEquals(bytes, found.single().bytes)
    }

    @Test
    fun aZipYieldsOnlyItsFonts() {
        val data = zip(
            "Family/Family-Regular.ttf" to byteArrayOf(1, 2, 3),
            "Family/Family-Bold.OTF" to byteArrayOf(4, 5),
            "Family/OFL.txt" to "licence".toByteArray(),
            "__MACOSX/Family/._Family-Regular.ttf" to byteArrayOf(7),
            "Family/" to ByteArray(0),
        )
        val found = FontArchives.read(ByteArrayInputStream(data), "fonts.zip")
        assertEquals(listOf("Family-Regular.ttf", "Family-Bold.OTF"), found.map { it.name })
        assertContentEquals(byteArrayOf(4, 5), found[1].bytes)
    }
}
