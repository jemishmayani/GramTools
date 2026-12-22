package com.insula.gramtools.core.storage

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AppSettingsTest {
    @Test
    fun tipsShowOnceAndComeBackWhenAsked() = runTest {
        val dir = kotlin.io.path.createTempDirectory("settings").toFile()
        val store = PreferenceDataStoreFactory.create(scope = backgroundScope) { java.io.File(dir, "settings.preferences_pb") }
        val settings = AppSettings(store)
        assertTrue(settings.tipsSeen.first().isEmpty())
        settings.markTipSeen("long_press")
        settings.markTipSeen("animation")
        assertEquals(setOf("long_press", "animation"), settings.tipsSeen.first())
        settings.resetTips()
        assertTrue(settings.tipsSeen.first().isEmpty(), "Show tips again brings every tip back")
        dir.deleteRecursively()
    }

    @Test
    fun aBackupsSettingsAreAddedToWhatIsHere() = runTest {
        val dir = kotlin.io.path.createTempDirectory("settings").toFile()
        fun phone(name: String) = AppSettings(PreferenceDataStoreFactory.create(scope = backgroundScope) { java.io.File(dir, "$name.preferences_pb") })
        fun style(name: String, width: Int) = SavedTextStyle(name, com.insula.gramtools.core.model.TypeStyle(), width)
        val old = phone("old")
        old.saveTextStyle(style("Title", 1080))
        old.saveTextStyle(style("Quote", 1080))
        old.createCollection("Headings")
        old.toggleInCollection("Headings", "inter")
        old.toggleFavoriteFont("montserrat")
        val text = old.forBackup()

        val new = phone("new")
        new.saveTextStyle(style("title", 500))
        new.createCollection("Headings")
        new.toggleInCollection("Headings", "lora")
        repeat(2) { new.restore(text) }
        assertEquals(listOf("title" to 500, "Quote" to 1080), new.savedTextStyles.first().map { it.name to it.slideWidth }, "the one here stays as it is")
        assertEquals(listOf("lora", "inter"), new.fontCollections.first().single().members)
        assertEquals(listOf("montserrat"), new.favoriteFonts.first())
        new.restore("not a backup")
        assertEquals(2, new.savedTextStyles.first().size)
        dir.deleteRecursively()
    }
}
