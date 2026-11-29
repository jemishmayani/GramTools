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
}
