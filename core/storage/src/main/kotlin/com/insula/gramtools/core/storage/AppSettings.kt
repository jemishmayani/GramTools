package com.insula.gramtools.core.storage

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Small app-wide settings. Create exactly one instance per process. */
class AppSettings(private val dataStore: DataStore<Preferences>) {

    val themeMode: Flow<ThemeMode> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { prefs ->
            prefs[THEME]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM
        }

    /** True once the editor's first-use hint has been dismissed. */
    val editorHintSeen: Flow<Boolean> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { it[EDITOR_HINT] ?: false }

    suspend fun markEditorHintSeen() {
        dataStore.edit { it[EDITOR_HINT] = true }
    }

    /** Favorite font family ids, in the order they were starred. */
    val favoriteFonts: Flow<List<String>> = listFlow(FAVORITE_FONTS)

    /** Most recently used font family ids, newest first (at most [RECENT_LIMIT]). */
    val recentFonts: Flow<List<String>> = listFlow(RECENT_FONTS)

    suspend fun toggleFavoriteFont(familyId: String) {
        dataStore.edit { prefs ->
            val list = decode(prefs[FAVORITE_FONTS])
            prefs[FAVORITE_FONTS] = encode(if (familyId in list) list - familyId else list + familyId)
        }
    }

    suspend fun markFontUsed(familyId: String) {
        dataStore.edit { prefs ->
            prefs[RECENT_FONTS] = encode((listOf(familyId) + decode(prefs[RECENT_FONTS]).filter { it != familyId }).take(RECENT_LIMIT))
        }
    }

    private fun listFlow(key: Preferences.Key<String>): Flow<List<String>> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { decode(it[key]) }

    private fun decode(raw: String?): List<String> = raw?.split('\n')?.filter { it.isNotBlank() }.orEmpty()
    private fun encode(list: List<String>): String = list.joinToString("\n")

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { it[THEME] = mode.name }
    }

    companion object {
        private val THEME = stringPreferencesKey("theme_mode")
        private val EDITOR_HINT = booleanPreferencesKey("editor_hint_seen")
        private val FAVORITE_FONTS = stringPreferencesKey("favorite_fonts")
        private val RECENT_FONTS = stringPreferencesKey("recent_fonts")
        const val RECENT_LIMIT = 12

        fun create(context: Context) = AppSettings(
            PreferenceDataStoreFactory.create { context.preferencesDataStoreFile("settings") },
        )
    }
}
