package com.insula.gramtools.core.storage

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/**
 * A text style the user saved. [slideWidth] is the slide width it was made on, so sizes can be
 * scaled to fit projects of other sizes.
 */
@kotlinx.serialization.Serializable
data class SavedTextStyle(val name: String, val style: com.insula.gramtools.core.model.TypeStyle, val slideWidth: Int)

/** A song used in a design: the name of its copy ([fileName], in that design's folder) and what it's called. */
@kotlinx.serialization.Serializable
data class UsedSong(val fileName: String, val title: String, val artist: String? = null, val lengthMs: Long)

/** A named group of fonts. */
@kotlinx.serialization.Serializable
data class FontCollection(val name: String, val members: List<String>)

/** Small app-wide settings. Create exactly one instance per process. */
class AppSettings(private val dataStore: DataStore<Preferences>) {

    /**
     * Makes [change] to the stored settings. False when it couldn't be written (a full phone): the
     * settings stay as they were, and the app carries on.
     */
    private suspend fun keep(change: (MutablePreferences) -> Unit): Boolean = try {
        dataStore.edit { change(it) }
        true
    } catch (e: IOException) {
        false
    }

    val themeMode: Flow<ThemeMode> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { prefs ->
            prefs[THEME]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.LIGHT
        }

    /** True once the editor's first-use hint has been dismissed. */
    val editorHintSeen: Flow<Boolean> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { it[EDITOR_HINT] ?: false }

    suspend fun markEditorHintSeen() {
        keep { it[EDITOR_HINT] = true }
    }

    /** One-time tips already dismissed, by id. */
    val tipsSeen: Flow<Set<String>> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { it[TIPS_SEEN].orEmpty() }

    /** Tip [id] is never shown again. */
    suspend fun markTipSeen(id: String) {
        keep { it[TIPS_SEEN] = it[TIPS_SEEN].orEmpty() + id }
    }

    /** Every one-time tip shows again (Settings › Show tips again). */
    suspend fun resetTips() {
        keep { it.remove(TIPS_SEEN) }
    }

    /** Favorite font family ids, in the order they were starred. */
    val favoriteFonts: Flow<List<String>> = listFlow(FAVORITE_FONTS)

    /** Most recently used font family ids, newest first (at most [RECENT_LIMIT]). */
    val recentFonts: Flow<List<String>> = listFlow(RECENT_FONTS)

    suspend fun toggleFavoriteFont(familyId: String) {
        keep { prefs ->
            val list = decode(prefs[FAVORITE_FONTS])
            prefs[FAVORITE_FONTS] = encode(if (familyId in list) list - familyId else list + familyId)
        }
    }

    suspend fun markFontUsed(familyId: String) {
        keep { prefs ->
            prefs[RECENT_FONTS] = encode((listOf(familyId) + decode(prefs[RECENT_FONTS]).filter { it != familyId }).take(RECENT_LIMIT))
        }
    }

    /**
     * Named font collections. Members are font keys: a bundled family id, or "i:" + an imported
     * font's id. Favorites and Recent use the same keys.
     */
    val fontCollections: Flow<List<FontCollection>> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { decodeCollections(it[FONT_COLLECTIONS]) }

    suspend fun createCollection(name: String) {
        val clean = name.trim().take(40)
        if (clean.isEmpty()) return
        editCollections { list -> if (list.any { it.name.equals(clean, ignoreCase = true) }) list else list + FontCollection(clean, emptyList()) }
    }

    suspend fun toggleInCollection(name: String, fontKey: String) = editCollections { list ->
        list.map { c ->
            if (c.name != name) c
            else c.copy(members = if (fontKey in c.members) c.members - fontKey else c.members + fontKey)
        }
    }

    suspend fun deleteCollection(name: String) = editCollections { list -> list.filter { it.name != name } }

    /** Drops a deleted font from favorites, recent and every collection. */
    suspend fun forgetFont(fontKey: String) {
        keep { prefs ->
            prefs[FAVORITE_FONTS] = encode(decode(prefs[FAVORITE_FONTS]) - fontKey)
            prefs[RECENT_FONTS] = encode(decode(prefs[RECENT_FONTS]) - fontKey)
            prefs[FONT_COLLECTIONS] = encodeCollections(decodeCollections(prefs[FONT_COLLECTIONS]).map { it.copy(members = it.members - fontKey) })
        }
    }

    /** Text styles the user saved, newest first. App-wide, so they work in every project. */
    val savedTextStyles: Flow<List<SavedTextStyle>> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { decodeStyles(it[SAVED_STYLES]) }

    /** False when it couldn't be saved (a full phone). */
    suspend fun saveTextStyle(style: SavedTextStyle): Boolean {
        return keep { prefs ->
            val list = decodeStyles(prefs[SAVED_STYLES]).filter { !it.name.equals(style.name, ignoreCase = true) }
            prefs[SAVED_STYLES] = encodeStyles((listOf(style) + list).take(STYLE_LIMIT))
        }
    }

    suspend fun deleteTextStyle(name: String) {
        keep { prefs -> prefs[SAVED_STYLES] = encodeStyles(decodeStyles(prefs[SAVED_STYLES]).filter { it.name != name }) }
    }

    /** The entries of a saved list that can be read: one damaged entry never takes the others with it. */
    private fun <T> decodeEach(raw: String?, json: kotlinx.serialization.json.Json, serializer: kotlinx.serialization.KSerializer<T>): List<T> {
        val entries = raw?.let { runCatching { json.parseToJsonElement(it) as? kotlinx.serialization.json.JsonArray }.getOrNull() }.orEmpty()
        return entries.mapNotNull { e -> runCatching { json.decodeFromJsonElement(serializer, e) }.getOrNull() }
    }

    private val stylesSerializer = kotlinx.serialization.builtins.ListSerializer(SavedTextStyle.serializer())

    private fun decodeStyles(raw: String?): List<SavedTextStyle> =
        decodeEach(raw, com.insula.gramtools.core.model.ProjectJson.json, SavedTextStyle.serializer())

    private fun encodeStyles(list: List<SavedTextStyle>): String = com.insula.gramtools.core.model.ProjectJson.json.encodeToString(stylesSerializer, list)

    /** True once the user has seen the note about licenses for fonts they import. */
    val fontImportNoticeSeen: Flow<Boolean> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { it[FONT_IMPORT_NOTICE] ?: false }

    suspend fun markFontImportNoticeSeen() {
        keep { it[FONT_IMPORT_NOTICE] = true }
    }

    private suspend fun editCollections(change: (List<FontCollection>) -> List<FontCollection>) {
        keep { prefs -> prefs[FONT_COLLECTIONS] = encodeCollections(change(decodeCollections(prefs[FONT_COLLECTIONS]))) }
    }

    private val collectionsJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
    private val collectionsSerializer = kotlinx.serialization.builtins.ListSerializer(FontCollection.serializer())

    private fun decodeCollections(raw: String?): List<FontCollection> =
        decodeEach(raw, collectionsJson, FontCollection.serializer())

    private fun encodeCollections(list: List<FontCollection>): String = collectionsJson.encodeToString(collectionsSerializer, list)

    private fun listFlow(key: Preferences.Key<String>): Flow<List<String>> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { decode(it[key]) }

    private fun decode(raw: String?): List<String> = raw?.split('\n')?.filter { it.isNotBlank() }.orEmpty()
    private fun encode(list: List<String>): String = list.joinToString("\n")

    /** Looks the user saved (Looks tool), newest first. App-wide. */
    val savedLooks: Flow<List<com.insula.gramtools.core.model.Look>> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { decodeLooks(it[SAVED_LOOKS]) }

    /** Songs used in designs, the last one first. */
    val usedSongs: Flow<List<UsedSong>> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { decodeEach(it[USED_SONGS], collectionsJson, UsedSong.serializer()) }

    suspend fun songUsed(song: UsedSong) {
        keep { prefs ->
            val before = decodeEach(prefs[USED_SONGS], collectionsJson, UsedSong.serializer())
            // Picked again from the list, it keeps the artist it had.
            val now = song.copy(artist = song.artist ?: before.firstOrNull { it.fileName == song.fileName }?.artist)
            prefs[USED_SONGS] = collectionsJson.encodeToString(
                kotlinx.serialization.builtins.ListSerializer(UsedSong.serializer()), (listOf(now) + before.filter { it.fileName != song.fileName }).take(USED_LIMIT),
            )
        }
    }

    /** False when it couldn't be saved (a full phone). */
    suspend fun saveLook(look: com.insula.gramtools.core.model.Look): Boolean {
        return keep { prefs ->
            val list = decodeLooks(prefs[SAVED_LOOKS]).filter { it.id != look.id && !it.name.equals(look.name, ignoreCase = true) }
            prefs[SAVED_LOOKS] = encodeLooks((listOf(look) + list).take(LOOK_LIMIT))
        }
    }

    suspend fun deleteLook(id: String) {
        keep { prefs -> prefs[SAVED_LOOKS] = encodeLooks(decodeLooks(prefs[SAVED_LOOKS]).filter { it.id != id }) }
    }

    private val looksSerializer = kotlinx.serialization.builtins.ListSerializer(com.insula.gramtools.core.model.Look.serializer())

    private fun decodeLooks(raw: String?): List<com.insula.gramtools.core.model.Look> =
        decodeEach(raw, collectionsJson, com.insula.gramtools.core.model.Look.serializer())

    private fun encodeLooks(list: List<com.insula.gramtools.core.model.Look>): String = collectionsJson.encodeToString(looksSerializer, list)

    /** How the editor's toolbar groups and tools are arranged (Settings → Toolbar order). */
    /** Two-finger tap undoes and three-finger tap redoes in the editor. Off unless chosen. */
    val fingerTaps: Flow<Boolean> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { it[FINGER_TAPS] ?: false }

    suspend fun setFingerTaps(on: Boolean) {
        keep { it[FINGER_TAPS] = on }
    }

    val toolOrder: Flow<ToolOrder> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { prefs -> prefs[TOOL_ORDER]?.let { runCatching { collectionsJson.decodeFromString(ToolOrder.serializer(), it) }.getOrNull() } ?: ToolOrder() }

    suspend fun setToolOrder(order: ToolOrder) {
        keep { it[TOOL_ORDER] = collectionsJson.encodeToString(ToolOrder.serializer(), order) }
    }

    /** When everything was last backed up, or null. */
    val lastBackup: Flow<Long?> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { it[LAST_BACKUP] }

    suspend fun markBackedUp(at: Long) {
        keep { it[LAST_BACKUP] = at }
    }

    /** How Home's designs are ordered. */
    val homeSort: Flow<HomeSort> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { p -> HomeSort.entries.firstOrNull { it.name == p[HOME_SORT] } ?: HomeSort.EDITED }

    suspend fun setHomeSort(sort: HomeSort) {
        keep { it[HOME_SORT] = sort.name }
    }

    /** Home doesn't offer to back up before this moment ("Later" was tapped), or null. */
    val backupPutOff: Flow<Long?> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { it[BACKUP_PUT_OFF] }

    suspend fun putOffBackup(until: Long) {
        keep { it[BACKUP_PUT_OFF] = until }
    }

    /** Looking for a new version once a day; on unless it's switched off. */
    val checkUpdates: Flow<Boolean> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { it[CHECK_UPDATES] ?: true }

    suspend fun setCheckUpdates(on: Boolean) {
        keep { it[CHECK_UPDATES] = on }
    }

    /** When the releases page last answered, or null. */
    val lastUpdateCheck: Flow<Long?> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { it[LAST_UPDATE_CHECK] }

    /** The newer version that was there then, or null. */
    val foundRelease: Flow<AppRelease?> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { prefs -> prefs[FOUND_RELEASE]?.let { runCatching { com.insula.gramtools.core.model.ProjectJson.json.decodeFromString(AppRelease.serializer(), it) }.getOrNull() } }

    suspend fun markUpdateCheck(at: Long, found: AppRelease?) {
        keep { prefs ->
            prefs[LAST_UPDATE_CHECK] = at
            if (found == null) prefs.remove(FOUND_RELEASE) else prefs[FOUND_RELEASE] = com.insula.gramtools.core.model.ProjectJson.json.encodeToString(AppRelease.serializer(), found)
        }
    }

    /** The version Home doesn't mention again ("Later" was tapped); the one after it is mentioned. */
    val releasePutOff: Flow<String?> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { it[RELEASE_PUT_OFF] }

    suspend fun putOffRelease(version: String) {
        keep { it[RELEASE_PUT_OFF] = version }
    }

    @kotlinx.serialization.Serializable
    private data class Saved(
        val looks: List<com.insula.gramtools.core.model.Look> = emptyList(),
        val textStyles: List<SavedTextStyle> = emptyList(),
        val fontCollections: List<FontCollection> = emptyList(),
        val favoriteFonts: List<String> = emptyList(),
    )

    /** Saved looks and text styles, font collections and favorite fonts, for a backup. */
    suspend fun forBackup(): String {
        val saved = Saved(savedLooks.first(), savedTextStyles.first(), fontCollections.first(), favoriteFonts.first())
        return com.insula.gramtools.core.model.ProjectJson.json.encodeToString(Saved.serializer(), saved)
    }

    /** Adds what [text] (from [forBackup]) holds and this phone doesn't; what's here stays as it is. */
    suspend fun restore(text: String) {
        val saved = runCatching { com.insula.gramtools.core.model.ProjectJson.json.decodeFromString(Saved.serializer(), text) }.getOrNull() ?: return
        keep { prefs ->
            val looks = decodeLooks(prefs[SAVED_LOOKS])
            prefs[SAVED_LOOKS] = encodeLooks(
                (looks + saved.looks.filter { l -> looks.none { it.id == l.id || it.name.equals(l.name, ignoreCase = true) } }).take(LOOK_LIMIT),
            )
            val styles = decodeStyles(prefs[SAVED_STYLES])
            prefs[SAVED_STYLES] = encodeStyles(
                (styles + saved.textStyles.filter { s -> styles.none { it.name.equals(s.name, ignoreCase = true) } }).take(STYLE_LIMIT),
            )
            val groups = decodeCollections(prefs[FONT_COLLECTIONS])
            prefs[FONT_COLLECTIONS] = encodeCollections(
                groups.map { g -> g.copy(members = (g.members + saved.fontCollections.filter { it.name.equals(g.name, ignoreCase = true) }.flatMap { it.members }).distinct()) } +
                    saved.fontCollections.filter { c -> groups.none { it.name.equals(c.name, ignoreCase = true) } },
            )
            prefs[FAVORITE_FONTS] = encode((decode(prefs[FAVORITE_FONTS]) + saved.favoriteFonts).distinct())
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        keep { it[THEME] = mode.name }
    }

    companion object {
        private val THEME = stringPreferencesKey("theme_mode")
        private val EDITOR_HINT = booleanPreferencesKey("editor_hint_seen")
        private val TIPS_SEEN = stringSetPreferencesKey("tips_seen")
        private val FINGER_TAPS = booleanPreferencesKey("finger_taps")
        private val FAVORITE_FONTS = stringPreferencesKey("favorite_fonts")
        private val RECENT_FONTS = stringPreferencesKey("recent_fonts")
        private val FONT_COLLECTIONS = stringPreferencesKey("font_collections")
        private val SAVED_STYLES = stringPreferencesKey("saved_text_styles")
        private val FONT_IMPORT_NOTICE = booleanPreferencesKey("font_import_notice_seen")
        // v2 (Phase 10b): the groups were rearranged, so an order saved for the old groups is set
        // aside once (under its old key) and the new arrangement starts fresh.
        private val TOOL_ORDER = stringPreferencesKey("tool_order_v3")
        private val USED_SONGS = stringPreferencesKey("used_songs")
        const val USED_LIMIT = 12
        private val SAVED_LOOKS = stringPreferencesKey("saved_looks")
        private val LAST_BACKUP = longPreferencesKey("last_backup")
        private val HOME_SORT = stringPreferencesKey("home_sort")
        private val BACKUP_PUT_OFF = longPreferencesKey("backup_put_off")
        private val CHECK_UPDATES = booleanPreferencesKey("check_updates")
        private val LAST_UPDATE_CHECK = longPreferencesKey("last_update_check")
        private val FOUND_RELEASE = stringPreferencesKey("found_release")
        private val RELEASE_PUT_OFF = stringPreferencesKey("release_put_off")
        // Far more than anyone saves: past these, the oldest one goes.
        const val LOOK_LIMIT = 200
        const val STYLE_LIMIT = 200
        const val RECENT_LIMIT = 12

        fun create(context: Context) = AppSettings(
            PreferenceDataStoreFactory.create(
                // A damaged settings file is set aside and started afresh; until then nothing could be saved again.
                corruptionHandler = androidx.datastore.core.handlers.ReplaceFileCorruptionHandler {
                    val file = context.preferencesDataStoreFile("settings")
                    runCatching { file.copyTo(java.io.File(file.path + ".damaged"), overwrite = true) }
                    emptyPreferences()
                },
            ) { context.preferencesDataStoreFile("settings") },
        )
    }
}
