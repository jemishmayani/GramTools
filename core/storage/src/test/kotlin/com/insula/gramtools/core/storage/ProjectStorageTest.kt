package com.insula.gramtools.core.storage

import com.insula.gramtools.core.model.Migration
import com.insula.gramtools.core.model.ProjectJson
import com.insula.gramtools.core.model.ProjectMigrator
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProjectStorageTest {
    @get:Rule val tmp = TemporaryFolder()

    private var now = 1_000L
    private fun storage(migrator: ProjectMigrator = ProjectMigrator.Default) =
        ProjectStorage(tmp.root, clock = { now }, migrator = migrator)

    private fun file(id: String, name: String) = File(tmp.root, "projects/$id/$name")

    @Test
    fun saveThenLoadReturnsSavedProject() {
        val s = storage()
        val saved = s.save(testProject())
        assertEquals(1_000L, saved.updatedAt)
        val result = assertIs<LoadResult.Loaded>(s.load("p1"))
        assertEquals(saved, result.project)
        assertFalse(result.recoveredFromPrevious)
        assertNull(result.migratedFrom)
    }

    @Test
    fun movingADesignToAFolderDoesntCountAsAnEdit() {
        val s = storage()
        val saved = s.save(testProject())
        now = 9_000L
        s.setFolder("p1", "Reels")
        assertEquals("Reels", s.list().single().folder)
        assertEquals(saved.copy(folder = "Reels"), assertIs<LoadResult.Loaded>(s.load("p1")).project, "nothing else changes, the date included")
        s.setFolder("p1", "")
        assertEquals("", s.list().single().folder)
    }

    @Test
    fun aDesignThatCouldntBeMadeLeavesNothingBehind() {
        val s = storage()
        s.save(testProject())
        assertFailsWith<java.io.IOException> {
            s.making("copy") {
                File(s.assetsDir("copy").apply { mkdirs() }, "photo.jpg").writeText("half")
                throw java.io.IOException("No space left on device")
            }
        }
        assertFalse(s.projectDir("copy").exists())
        assertEquals(listOf("p1"), s.list().map { it.id }, "the other designs are untouched")
    }

    @Test
    fun aDeletedDesignCanBePutBackAsItWas() {
        val s = storage()
        val saved = s.save(testProject())
        File(s.assetsDir("p1").apply { mkdirs() }, "photo.jpg").writeText("photo")
        now = 5_000L
        assertTrue(s.trash("p1"))
        assertEquals(emptyList(), s.list())
        assertIs<LoadResult.NotFound>(s.load("p1"))
        assertEquals(listOf("p1" to 5_000L), s.trashed().map { it.meta.id to it.deletedAt })
        assertEquals(0L, s.space().designs)
        assertTrue(s.space().deleted > 0L)

        assertTrue(s.restore("p1"))
        assertEquals(saved, assertIs<LoadResult.Loaded>(s.load("p1")).project)
        assertEquals("photo", File(s.assetsDir("p1"), "photo.jpg").readText())
        assertEquals(emptyList(), s.trashed())
        assertEquals(0L, s.space().deleted)
        assertFalse(s.restore("p1"), "there's nothing left to put back")
        assertFalse(s.trash("never made"))
    }

    @Test
    fun deletedDesignsGoForGoodAfterThirtyDays() {
        val s = storage()
        s.save(testProject("a"))
        s.save(testProject("b"))
        s.trash("a")
        val day = 24L * 60 * 60 * 1000
        now += 20 * day
        s.trash("b")
        now += 11 * day
        assertEquals(listOf("b"), s.trashed().map { it.meta.id })
        assertFalse(File(tmp.root, "deleted/a").exists())
        // A design with the same id has come back from a backup: the one here isn't replaced.
        s.save(testProject("b", name = "From backup"))
        assertFalse(s.restore("b"))
        assertEquals("From backup", s.list().single().name)
        s.emptyTrash()
        assertEquals(emptyList(), s.trashed())
        assertEquals("From backup", s.list().single().name)
    }

    @Test
    fun openingWaitsForTheLastSaveOfTheSameDesign() = kotlinx.coroutines.runBlocking {
        val s = storage()
        s.save(testProject(name = "Before"))
        val saving = kotlinx.coroutines.CompletableDeferred<Unit>()
        val job = launch {
            saving.await()
            s.save(testProject(name = "After"))
        }
        s.finishing("p1", job)
        val opened = async { s.awaitSaved("p1"); assertIs<LoadResult.Loaded>(s.load("p1")).project.name }
        kotlinx.coroutines.yield()
        saving.complete(Unit)
        assertEquals("After", opened.await())
        s.awaitSaved("p1")
        assertFalse(s.awaitAllSaved(), "nothing is waited for once it's saved")
    }

    @Test
    fun aSaveThatFailsKeepsTheDesignAndNoHalfFile() {
        val s = storage()
        s.save(testProject(color = 1))
        // Something in the temp file's place makes the write fail, as a full phone would.
        assertTrue(file("p1", "project.json.tmp").mkdirs())
        assertFailsWith<java.io.IOException> { s.save(testProject(color = 2)) }
        assertFalse(file("p1", "project.json.tmp").exists())
        assertTrue(file("p1", "project.json").readText().contains("#00000001"))
    }

    @Test
    fun secondSaveKeepsPreviousCopy() {
        val s = storage()
        s.save(testProject(color = 1))
        now = 2_000
        s.save(testProject(color = 2))
        assertTrue(file("p1", "project.prev.json").readText().contains("#00000001"))
        assertTrue(file("p1", "project.json").readText().contains("#00000002"))
        assertFalse(file("p1", "project.json.tmp").exists())
    }

    @Test
    fun corruptCurrentFileRecoversFromPrevious() {
        val s = storage()
        s.save(testProject(color = 1)); s.save(testProject(color = 2))
        file("p1", "project.json").writeText("{ truncated")
        val result = assertIs<LoadResult.Loaded>(s.load("p1"))
        assertTrue(result.recoveredFromPrevious)
        assertEquals("#00000001", (result.project.background as com.insula.gramtools.core.model.Fill.Solid).color.toHex())
    }

    @Test
    fun crashBetweenRotateAndRenameRecovers() {
        val s = storage()
        s.save(testProject(color = 1)); s.save(testProject(color = 2))
        // Simulate: current moved to prev, tmp written but never renamed.
        file("p1", "project.json").renameTo(file("p1", "project.json.tmp"))
        // A fresh one may be a save still being written: it's left alone.
        assertIs<LoadResult.Loaded>(s.load("p1"))
        assertTrue(file("p1", "project.json.tmp").exists())
        // An old one is a leftover from the crash.
        file("p1", "project.json.tmp").setLastModified(System.currentTimeMillis() - 5 * 60_000L)
        val result = assertIs<LoadResult.Loaded>(s.load("p1"))
        assertTrue(result.recoveredFromPrevious)
        assertFalse(file("p1", "project.json.tmp").exists()) // leftover cleaned up
    }

    @Test
    fun bothFilesCorruptReportsErrorAndTouchesNothing() {
        val s = storage()
        s.save(testProject()); s.save(testProject())
        file("p1", "project.json").writeText("bad current")
        file("p1", "project.prev.json").writeText("bad previous")
        val before = File(tmp.root, "projects/p1").listFiles()!!.associate { it.name to it.readText() }

        assertIs<LoadResult.Corrupt>(s.load("p1"))

        val after = File(tmp.root, "projects/p1").listFiles()!!.associate { it.name to it.readText() }
        assertEquals(before, after)
    }

    @Test
    fun newerVersionIsRefusedAndUntouched() {
        val s = storage()
        s.save(testProject())
        val f = file("p1", "project.json")
        val newer = f.readText().replace("\"schemaVersion\":${ProjectJson.CURRENT_SCHEMA_VERSION}", "\"schemaVersion\":99")
        f.writeText(newer)
        val result = assertIs<LoadResult.NewerVersion>(s.load("p1"))
        assertEquals(99, result.fileVersion)
        assertEquals(newer, f.readText())
    }

    @Test
    fun migratedLoadBacksUpOriginal() {
        storage().save(testProject())
        val original = file("p1", "project.json").readText()
        // Pretend a newer app version exists, one schema step ahead of today's.
        val current = ProjectJson.CURRENT_SCHEMA_VERSION
        val next = ProjectMigrator(currentVersion = current + 1, migrations = (1..current).associateWith { Migration { j -> j } })

        val result = assertIs<LoadResult.Loaded>(storage(next).load("p1"))
        assertEquals(current, result.migratedFrom)
        assertEquals(current + 1, result.project.schemaVersion)
        assertEquals(original, file("p1", "project.v$current.bak.json").readText())
    }

    @Test
    fun listReturnsNewestFirstFromMeta() {
        val s = storage()
        now = 1; s.save(testProject("a", "Older"))
        now = 5; s.save(testProject("b", "Newer"))
        val list = s.list()
        assertEquals(listOf("b", "a"), list.map { it.id })
        assertEquals(2, list.first().slideCount)
    }

    @Test
    fun listRebuildsMissingMetaAndSkipsBrokenProjects() {
        val s = storage()
        s.save(testProject("ok"))
        file("ok", "meta.json").delete()
        File(tmp.root, "projects/broken").mkdirs()
        File(tmp.root, "projects/broken/project.json").writeText("nope")

        assertEquals(listOf("ok"), s.list().map { it.id })
        assertTrue(file("ok", "meta.json").exists())
    }

    @Test
    fun missingProjectAndDelete() {
        val s = storage()
        assertEquals(LoadResult.NotFound, s.load("ghost"))
        s.save(testProject())
        assertTrue(s.delete("p1"))
        assertEquals(LoadResult.NotFound, s.load("p1"))
        assertTrue(s.list().isEmpty())
    }

    @Test
    fun unsafeIdsAreRejected() {
        val s = storage()
        for (bad in listOf("", "..", "a/b", "a\\b")) {
            assertFailsWith<IllegalArgumentException>(bad) { s.projectDir(bad) }
        }
    }

    @Test
    fun savedFileIsCurrentSchema() {
        storage().save(testProject())
        assertTrue(file("p1", "project.json").readText().contains("\"schemaVersion\":${ProjectJson.CURRENT_SCHEMA_VERSION}"))
    }
}
