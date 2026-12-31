package com.insula.gramtools.core.storage

import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.AssetType
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AssetStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + ByteArray(100) { it.toByte() }
    private val png = byteArrayOf(0x89.toByte()) + "PNG\r\n".toByteArray() + ByteArray(20)

    @Test
    fun detectsFormats() {
        assertEquals(ImageFormat.JPEG, AssetStore.sniff(jpeg))
        assertEquals(ImageFormat.PNG, AssetStore.sniff(png))
        assertEquals(ImageFormat.WEBP, AssetStore.sniff("RIFF\u0000\u0000\u0000\u0000WEBPVP8 ".toByteArray()))
        assertEquals(ImageFormat.HEIF, AssetStore.sniff("\u0000\u0000\u0000\u0018ftypheic".toByteArray()))
        assertNull(AssetStore.sniff("GIF89a".toByteArray()))
    }

    @Test
    fun storesByContentHashAndDeduplicates() {
        val dir = File(tmp.root, "assets")
        val first = AssetStore.import(jpeg.inputStream(), dir)
        assertTrue(first.isNew)
        assertEquals("${first.sha256}.jpg", first.fileName)
        assertEquals(64, first.sha256.length)
        val again = AssetStore.import(jpeg.inputStream(), dir)
        assertFalse(again.isNew)
        assertEquals(first.fileName, again.fileName)
        assertEquals(listOf(first.fileName), dir.list()!!.toList()) // no temp files left behind
    }

    @Test
    fun refusesUnsupportedFilesAndLeavesNothing() {
        val dir = File(tmp.root, "assets")
        assertFailsWith<UnsupportedImageException> { AssetStore.import("GIF89a....".byteInputStream(), dir) }
        assertTrue(dir.list()!!.isEmpty())
    }

    @Test
    fun cleanupRemovesFilesTheProjectNoLongerLists() {
        val storage = ProjectStorage(tmp.root)
        val stored = AssetStore.import(jpeg.inputStream(), storage.assetsDir("p1"))
        AssetStore.import(png.inputStream(), storage.assetsDir("p1"))
        val project = testProject().copy(assets = mapOf("a" to Asset("a", AssetType.IMAGE, stored.fileName, stored.sha256, 1, 1)))
        assertEquals(1, storage.cleanUnusedAssetFiles(project))
        assertEquals(listOf(stored.fileName), storage.assetsDir("p1").list()!!.toList())

        storage.copyAssets("p1", "p2")
        assertEquals(listOf(stored.fileName), storage.assetsDir("p2").list()!!.toList())
    }

    @Test
    fun aPartOfADesignTakesOnlyItsOwnFiles() {
        val storage = ProjectStorage(tmp.root)
        val used = AssetStore.import(jpeg.inputStream(), storage.assetsDir("p1"))
        val other = AssetStore.import(png.inputStream(), storage.assetsDir("p1"))
        fun asset(s: StoredAsset) = Asset(s.sha256, AssetType.IMAGE, s.fileName, s.sha256, 1, 1)
        val part = testProject().copy(
            layers = emptyList(), background = com.insula.gramtools.core.model.Fill.ImageFill(used.sha256),
            assets = listOf(used, other).associate { it.sha256 to asset(it) },
        )
        storage.copyAssets("p1", "p2", only = part)
        assertEquals(listOf(used.fileName), storage.assetsDir("p2").list()!!.toList())
    }

    @Test
    fun aCopiedFileIsWhole() {
        val from = tmp.newFile("from.jpg").apply { writeBytes(jpeg) }
        val to = File(tmp.newFolder("to"), "x.jpg").apply { writeBytes(byteArrayOf(1)) } // half of an earlier try
        AssetStore.copyWhole(from, to)
        assertTrue(jpeg.contentEquals(to.readBytes()))
        assertEquals(listOf("x.jpg"), to.parentFile!!.list()!!.toList())
    }
}
