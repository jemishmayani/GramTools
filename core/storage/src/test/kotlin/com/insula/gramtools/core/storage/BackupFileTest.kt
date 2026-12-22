package com.insula.gramtools.core.storage

import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.AssetType
import com.insula.gramtools.core.model.ProjectJson
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A backup made on one phone comes back whole on another, and restoring never changes what's there. */
class BackupFileTest {
    @get:Rule val tmp = TemporaryFolder()

    private class Phone(val root: File) {
        var now = 1_000L
        val storage = ProjectStorage(root, clock = { now })
        val templates = Templates(root)
        val kits = BrandKits(root)
        val fonts = object : BackupFonts {
            val dir = File(root, "fonts")
            override fun files() = dir.listFiles()?.toList().orEmpty()
            override fun add(file: File): Boolean {
                val to = File(dir, file.name)
                if (to.exists()) return false
                file.copyTo(to)
                return true
            }
        }
        val backup = BackupFile(root, storage, templates, kits, fonts)

        fun design(id: String) = assertIs<LoadResult.Loaded>(storage.load(id)).project
        fun backUp(settings: String? = null): ByteArray = ByteArrayOutputStream().also { backup.write(it, 5_000L, settings) }.toByteArray()
        fun restore(bytes: ByteArray) = backup.restore(ByteArrayInputStream(bytes))
        fun leftovers() = File(root, "restore.tmp").exists()
    }

    private fun phone(name: String) = Phone(tmp.newFolder(name))

    private val video = ByteArray(300_000) { (it * 31).toByte() }

    /** Two designs (one with a video), a template, a Brand Kit with a logo, and a font. */
    private fun fullPhone() = phone("old").apply {
        val clip = Asset("v", AssetType.VIDEO, "v.mp4", "v", 1080, 1920, durationMs = 5_000)
        storage.assetsDir("p1").mkdirs()
        File(storage.assetsDir("p1"), "v.mp4").writeBytes(video)
        File(storage.assetsDir("p1"), "unused.jpg").writeBytes(byteArrayOf(9))
        storage.save(testProject("p1", "Holiday").copy(assets = mapOf("v" to clip)))
        storage.thumbnailFile("p1").writeBytes(byteArrayOf(7, 7))
        now = 2_000L
        storage.save(testProject("p2", "Quote"))
        templates.save(testProject("t0", "Weekly"), "Weekly", "Tips", tmp.newFolder(), now = 50L)
        val logo = kits.addLogoFile(byteArrayOf(1, 2, 3), "png", 10, 10)
        val kit = BrandKit(name = "Clinic", logos = listOf(logo))
        kits.save(kit)
        kits.setActive(kit.id)
        File(root, "fonts").mkdirs()
        File(root, "fonts/mine.ttf").writeBytes(byteArrayOf(4, 5))
    }

    @Test
    fun everythingComesBackOnANewPhone() {
        val old = fullPhone()
        val new = phone("new")
        val count = new.restore(old.backUp(settings = "{\"x\":1}"))
        assertEquals(BackupCount(designs = 2, templates = 1, brandKits = 1, fonts = 1, settings = "{\"x\":1}"), count)
        assertEquals(old.design("p1"), new.design("p1"), "the design, its name and its date")
        assertContentEquals(video, File(new.storage.assetsDir("p1"), "v.mp4").readBytes())
        assertContentEquals(byteArrayOf(7, 7), new.storage.thumbnailFile("p1").readBytes())
        assertFalse(File(new.storage.assetsDir("p1"), "unused.jpg").exists(), "files no design uses stay behind")
        assertEquals(old.storage.list(), new.storage.list(), "Home shows the same designs in the same order")
        assertEquals(old.templates.list(), new.templates.list())
        assertEquals("Weekly", new.templates.load(new.templates.list().single().id)!!.name)
        assertEquals(old.kits.kits.value, new.kits.kits.value)
        assertEquals("Clinic", new.kits.active.value!!.name)
        assertContentEquals(byteArrayOf(1, 2, 3), new.kits.logoFile(new.kits.active.value!!.logos.single()).readBytes())
        assertFalse(new.leftovers())
    }

    @Test
    fun restoringTwiceAddsNothingNew() {
        val old = fullPhone()
        val file = old.backUp()
        val again = old.restore(file)
        assertTrue(again.isEmpty, "$again")
        assertEquals(3, again.alreadyHere)
        val new = phone("new")
        new.restore(file)
        assertTrue(new.restore(file).isEmpty)
        assertEquals(2, new.storage.list().size)
    }

    @Test
    fun aDesignChangedSinceIsKeptAndTheBackupsComesInBesideIt() {
        val p = fullPhone()
        val file = p.backUp()
        p.now = 9_000L
        val edited = p.storage.save(p.design("p1").copy(name = "Holiday, better"))
        val count = p.restore(file)
        assertEquals(1, count.designs)
        assertEquals(edited, p.design("p1"), "the one on the phone is untouched")
        val beside = p.storage.list().single { it.name == "Holiday (from backup)" }
        assertContentEquals(video, File(p.storage.assetsDir(beside.id), "v.mp4").readBytes())
        assertTrue(p.restore(file).isEmpty, "not added a second time")
        assertEquals(3, p.storage.list().size)
    }

    @Test
    fun aFileCutShortRestoresOnlyWholeDesigns() {
        val old = fullPhone()
        val file = old.backUp()
        val whole = file.size
        // The last one ends right before the closing entry: everything is there, but the file can't know that.
        val end = String(file, Charsets.ISO_8859_1).indexOf("end.json") - 30
        for (at in listOf(whole / 10, whole / 3, whole / 2, whole * 9 / 10, end)) {
            val new = phone("cut$at")
            val count = new.restore(file.copyOf(at))
            assertFalse(count.complete, "cut at $at of $whole")
            new.storage.list().forEach { m ->
                val d = new.design(m.id)
                d.assets.values.forEach { a -> assertEquals(video.size.toLong(), File(new.storage.assetsDir(m.id), a.fileName).length(), "cut at $at: ${m.name}") }
            }
            assertEquals(count.designs, new.storage.list().size)
            assertFalse(new.leftovers())
        }
    }

    @Test
    fun otherFilesAreRefused() {
        val p = phone("p")
        assertFailsWith<NotABackupException> { p.restore("hello".toByteArray()) }
        assertFailsWith<NotABackupException> { p.restore(ByteArray(0)) }
        assertFailsWith<NotABackupException> { p.restore(zip("photo.jpg" to "x")) }
        assertFailsWith<NewerBackupException> { p.restore(zip("backup.json" to "{\"format\":2,\"schema\":21,\"createdAt\":1,\"more\":true}")) }
        assertFailsWith<NewerBackupException> { p.restore(zip("backup.json" to "{\"format\":1,\"schema\":${ProjectJson.CURRENT_SCHEMA_VERSION + 1},\"createdAt\":1}")) }
        assertTrue(p.storage.list().isEmpty())
    }

    @Test
    fun namesThatLeadOutOfTheirFolderAreIgnored() {
        val p = phone("p")
        val design = ProjectJson.encode(testProject("ok"))
        val count = p.restore(
            zip(
                "backup.json" to HEADER,
                "../evil.txt" to "x",
                "designs/../../evil.txt" to "x",
                "designs/ok/project.json" to design,
                "designs/ok/assets/../../../../evil.txt" to "x",
                "designs/ok/assets/..\\evil.txt" to "x",
                "designs/other/project.json" to design, // says it's "ok"
                "brand/logos/../../evil.txt" to "x",
                "end.json" to "{}",
            ),
        )
        assertEquals(1, count.designs)
        assertEquals(1, count.unreadable)
        assertTrue(tmp.root.walkTopDown().none { it.name.contains("evil") })
    }

    @Test
    fun anUnreadableDesignDoesntStopTheRest() {
        val p = fullPhone()
        File(p.storage.projectDir("p2"), "project.json").writeText("{ broken")
        val count = p.backup.write(ByteArrayOutputStream(), 1L)
        assertEquals(1, count.designs)
        assertEquals(1, count.unreadable)
        val q = phone("q")
        val back = q.restore(zip("backup.json" to HEADER, "designs/a/project.json" to "{ broken", "designs/a/assets/x.jpg" to "x", "designs/b/project.json" to ProjectJson.encode(testProject("b")), "end.json" to "{}"))
        assertEquals(1, back.designs)
        assertEquals(1, back.unreadable)
        assertEquals(listOf("b"), q.storage.list().map { it.id })
    }

    @Test
    fun aRestoreThatIsStoppedLeavesWholeDesignsOnly() {
        val file = fullPhone().backUp()
        val new = phone("new")
        assertFailsWith<IOException> { new.backup.restore(ByteArrayInputStream(file)) { done, _ -> if (done == 1) throw IOException("stopped") } }
        assertEquals(1, new.storage.list().size)
        assertFalse(new.leftovers())
        assertEquals(1, new.restore(file).designs, "carrying on adds the other one")
    }

    @Test
    fun oldDesignsAreBroughtUpToDate() {
        val text = File("../model/src/test/resources/fixtures/project-v1.json").readText()
        val id = ProjectJson.load(text).project.id
        val p = phone("p")
        assertEquals(1, p.restore(zip("backup.json" to HEADER, "designs/$id/project.json" to text, "end.json" to "{}")).designs)
        assertNull(assertIs<LoadResult.Loaded>(p.storage.load(id)).migratedFrom)
    }

    @Test
    fun messagesSayWhatHappened() {
        assertEquals("Backed up 12 designs, 3 templates and 1 font.", BackupMessages.backedUp(BackupCount(12, 3, 0, 1)))
        assertEquals("Backed up your settings. There are no designs yet.", BackupMessages.backedUp(BackupCount()))
        assertEquals("Restored 1 design. 2 were already here.", BackupMessages.restored(BackupCount(1, alreadyHere = 2)))
        assertEquals("Everything in that backup is already here.", BackupMessages.restored(BackupCount(alreadyHere = 2)))
        assertTrue("cut short" in BackupMessages.restored(BackupCount(1, complete = false)))
    }

    @Test
    fun theFileOpensLikeAnyZip() {
        val names = mutableListOf<String>()
        ZipInputStream(ByteArrayInputStream(fullPhone().backUp())).use { z -> while (true) names += (z.nextEntry ?: break).name }
        assertEquals("backup.json", names.first())
        assertEquals("end.json", names.last())
        assertTrue("designs/p1/assets/v.mp4" in names)
    }

    private fun zip(vararg entries: Pair<String, String>): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { z -> entries.forEach { (n, t) -> z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() } }
    }.toByteArray()

    private companion object {
        val HEADER = "{\"format\":1,\"schema\":${ProjectJson.CURRENT_SCHEMA_VERSION},\"createdAt\":1,\"designs\":1}"
    }
}
