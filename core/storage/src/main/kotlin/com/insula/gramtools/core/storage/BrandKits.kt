package com.insula.gramtools.core.storage

import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.ColorRole
import com.insula.gramtools.core.model.FontRef
import com.insula.gramtools.core.model.ProjectJson
import com.insula.gramtools.core.model.newId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import java.io.File

/** A logo in a Brand Kit: a picture file kept in the kit store's private folder. */
@Serializable
data class BrandLogo(val id: String, val fileName: String, val width: Int, val height: Int)

/** One brand: colors by role, extra swatches, a heading/body font pairing, logos and text styles. */
@Serializable
data class BrandKit(
    val id: String = newId(),
    val name: String,
    val colors: Map<ColorRole, Color> = DefaultColors,
    val swatches: List<Color> = emptyList(),
    val headingFont: FontRef = FontRef(family = "montserrat", weight = 700),
    val bodyFont: FontRef = FontRef(family = "inter"),
    val logos: List<BrandLogo> = emptyList(),
    val textStyles: List<SavedTextStyle> = emptyList(),
) {
    /** Every brand color, role colors first: what pickers show first. */
    val allColors: List<Color> get() = (ColorRole.entries.mapNotNull { colors[it] } + swatches).distinct()

    companion object {
        val DefaultColors: Map<ColorRole, Color> = mapOf(
            ColorRole.PRIMARY to Color.fromHex("#FF2F6BFF"),
            ColorRole.SECONDARY to Color.fromHex("#FF0F766E"), // distinct from TEXT, so each role is its own swatch
            ColorRole.ACCENT to Color.fromHex("#FFFACC15"),
            ColorRole.BACKGROUND to Color.fromHex("#FFFFFFFF"),
            ColorRole.TEXT to Color.fromHex("#FF141418"),
        )
    }
}

@Serializable
private data class BrandKitFile(val kits: List<BrandKit> = emptyList(), val activeId: String? = null)

/**
 * The user's Brand Kits, app-wide (not inside projects): `brand/kits.json` plus a `logos` folder.
 * Writes are atomic (temp file + rename). Blocking: call off the main thread.
 */
class BrandKits(root: File) {
    private val dir = File(root, "brand")
    private val file = File(dir, "kits.json")
    val logosDir = File(dir, "logos")
    private val serializer = BrandKitFile.serializer()
    private val state = MutableStateFlow(read())

    val kits: StateFlow<List<BrandKit>> get() = kitsFlow
    private val kitsFlow = MutableStateFlow(state.value.kits)
    private val activeFlow = MutableStateFlow(state.value.let { s -> s.kits.firstOrNull { it.id == s.activeId } })

    /** The active kit, or null when none is chosen. */
    val active: StateFlow<BrandKit?> = activeFlow.asStateFlow()

    @Synchronized
    fun save(kit: BrandKit) = update { s ->
        val exists = s.kits.any { it.id == kit.id }
        s.copy(
            kits = if (exists) s.kits.map { if (it.id == kit.id) kit else it } else s.kits + kit,
            activeId = s.activeId ?: kit.id, // the first kit becomes active
        )
    }

    @Synchronized
    fun delete(id: String) {
        val kit = state.value.kits.firstOrNull { it.id == id } ?: return
        kit.logos.forEach { File(logosDir, it.fileName).delete() }
        update { s ->
            val left = s.kits.filter { it.id != id }
            s.copy(kits = left, activeId = if (s.activeId == id) left.firstOrNull()?.id else s.activeId)
        }
    }

    @Synchronized
    fun setActive(id: String?) = update { s -> s.copy(activeId = id?.takeIf { k -> s.kits.any { it.id == k } }) }

    /** Copies a logo picture into the store and returns it (add it to a kit with [save]). */
    @Synchronized
    fun addLogoFile(bytes: ByteArray, extension: String, width: Int, height: Int): BrandLogo {
        logosDir.mkdirs()
        val logo = BrandLogo(newId(), "${newId()}.${extension.lowercase().ifBlank { "png" }}", width, height)
        val tmp = File(logosDir, logo.fileName + ".tmp")
        tmp.writeBytes(bytes)
        tmp.renameTo(File(logosDir, logo.fileName))
        return logo
    }

    fun logoFile(logo: BrandLogo) = File(logosDir, logo.fileName)

    private fun update(change: (BrandKitFile) -> BrandKitFile) {
        val next = change(state.value)
        write(next)
        state.value = next
        kitsFlow.value = next.kits
        activeFlow.value = next.kits.firstOrNull { it.id == next.activeId }
    }

    private fun read(): BrandKitFile = runCatching {
        if (file.isFile) ProjectJson.json.decodeFromString(serializer, file.readText()) else BrandKitFile()
    }.getOrDefault(BrandKitFile())

    private fun write(content: BrandKitFile) {
        dir.mkdirs()
        val tmp = File(dir, "kits.json.tmp")
        tmp.writeText(ProjectJson.json.encodeToString(serializer, content))
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }
}
