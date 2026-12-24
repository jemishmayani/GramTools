package com.insula.gramtools.core.storage

import com.insula.gramtools.core.model.PixelSize
import com.insula.gramtools.core.model.ProjectKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class HomeSortTest {
    private fun meta(name: String, kind: ProjectKind, at: Long) = ProjectMeta("id-$name-$at", name, kind, PixelSize(1080, 1350), 1, at)
    private val all = listOf(
        meta("Diwali offer", ProjectKind.POST, 3), meta("brain fog", ProjectKind.CAROUSEL, 5),
        meta("Clinic tour", ProjectKind.REEL, 1), meta("Brain fog", ProjectKind.STORY, 4),
    )

    private fun names(query: String, sort: HomeSort) = HomeOrder.shown(all, query, sort) { it }.map { it.name }

    @Test
    fun ordersEachWay() {
        assertEquals(listOf("brain fog", "Brain fog", "Diwali offer", "Clinic tour"), names("", HomeSort.EDITED))
        assertEquals(listOf("Clinic tour", "Diwali offer", "Brain fog", "brain fog"), names("", HomeSort.OLDEST))
        assertEquals(listOf("brain fog", "Brain fog", "Clinic tour", "Diwali offer"), names("", HomeSort.NAME))
        assertEquals(listOf("Diwali offer", "Brain fog", "Clinic tour", "brain fog"), names("", HomeSort.KIND))
    }

    @Test
    fun findsByNameAndFormat() {
        assertEquals(listOf("brain fog", "Brain fog"), names(" FOG ", HomeSort.EDITED))
        assertEquals(listOf("Brain fog"), names("brain story", HomeSort.EDITED))
        assertEquals(listOf("Clinic tour"), names("reel", HomeSort.EDITED))
        assertEquals(emptyList(), names("nothing", HomeSort.EDITED))
    }

    @Test
    fun foldersByName() {
        fun inFolder(f: String) = meta("a", ProjectKind.POST, 1).copy(folder = f)
        assertEquals(listOf("Clinic" to 1, "migraine" to 2), HomeOrder.folders(listOf(inFolder("migraine"), inFolder(""), inFolder("Clinic"), inFolder("migraine"))))
        assertEquals("Clinic", HomeOrder.folderName("  clinic ", listOf("Clinic")))
        assertEquals("Sleep series", HomeOrder.folderName(" Sleep   series", listOf("Clinic")))
        assertEquals(HomeOrder.FOLDER_NAME, HomeOrder.folderName("x".repeat(99), emptyList()).length)
    }

    @Test
    fun remindsOnlyWhenThereIsSomethingToLose() {
        val day = 24L * 60 * 60 * 1000
        val now = 100 * day
        assertNull(BackupReminder.words(listOf(now, now), null, null, now))
        assertNotNull(BackupReminder.words(listOf(1, 2, 3), null, null, now))
        assertNull(BackupReminder.words(listOf(1, 2, 3), null, now + 1, now), "put off")
        assertNotNull(BackupReminder.words(listOf(1, 2, 3), null, now, now), "no longer put off")
        assertNull(BackupReminder.words(listOf(80 * day), 85 * day, null, now), "nothing changed since")
        assertNull(BackupReminder.words(listOf(99 * day), 90 * day, null, now), "a recent backup")
        assertEquals("1 design is new or changed since your last backup, 20 days ago.", BackupReminder.words(listOf(10, 99 * day), 80 * day, null, now))
    }
}
