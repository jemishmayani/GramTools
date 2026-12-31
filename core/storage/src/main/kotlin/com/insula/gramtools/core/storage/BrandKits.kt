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
    /**
     * Named brand colors (solid or gradient), each with a usage note and an optional role. When
     * empty (kits made before), [namedColors] builds the list from [colors] and [swatches].
     */
    val palette: List<BrandColor> = emptyList(),
) {
    /** The kit's colors as named entries: the saved palette, or one built from the older fields. */
    val namedColors: List<BrandColor>
        get() = palette.ifEmpty {
            ColorRole.entries.mapNotNull { role ->
                colors[role]?.let { BrandColor(id = "role-${role.name}", name = role.name.lowercase().replaceFirstChar { it.uppercase() }, paint = com.insula.gramtools.core.model.Fill.Solid(it), role = role) }
            } + swatches.mapIndexed { i, c -> BrandColor(id = "swatch-$i", name = "Swatch ${i + 1}", paint = com.insula.gramtools.core.model.Fill.Solid(c)) }
        }

    /** The color playing [role]: from the palette when it has one, else the older role map. */
    fun roleColor(role: ColorRole): Color? =
        namedColors.firstOrNull { it.role == role }?.mainColor ?: colors[role]

    /** Every brand color, role colors first: what pickers show first (a gradient gives its first color). */
    val allColors: List<Color>
        get() = (ColorRole.entries.mapNotNull { roleColor(it) } + namedColors.map { it.mainColor }).distinct()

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

/** One named brand color: e.g. "VOID", #0D1114, "Every slide background", role BACKGROUND. */
@Serializable
data class BrandColor(
    val id: String = newId(),
    val name: String,
    val paint: com.insula.gramtools.core.model.Fill,
    val note: String = "",
    val role: ColorRole? = null,
) {
    /** A single color standing for this entry (a gradient's first stop). */
    val mainColor: Color
        get() = when (val f = paint) {
            is com.insula.gramtools.core.model.Fill.Solid -> f.color
            is com.insula.gramtools.core.model.Fill.LinearGradient -> f.stops.first().color
            is com.insula.gramtools.core.model.Fill.RadialGradient -> f.stops.first().color
            is com.insula.gramtools.core.model.Fill.SweepGradient -> f.stops.first().color
            else -> Color.White
        }
}

@Serializable
private data class BrandKitFile(val kits: List<BrandKit> = emptyList(), val activeId: String? = null)

/**
 * The user's Brand Kits, app-wide (not inside projects): `brand/kits.json` plus a `logos` folder.
 * Writes are atomic (temp file + rename) and the save before is kept, in case the file is damaged. Blocking: call off the main thread.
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
            activeId = s.activeId, // a kit is used only when you turn it on (Brand Kits are optional)
        )
    }

    @Synchronized
    fun delete(id: String) {
        val kit = state.value.kits.firstOrNull { it.id == id } ?: return
        update { s ->
            val left = s.kits.filter { it.id != id }
            s.copy(kits = left, activeId = if (s.activeId == id) null else s.activeId)
        }
        // A copy of a kit has the same pictures: those stay.
        val used = state.value.kits.flatMap { it.logos }.mapTo(HashSet()) { it.fileName }
        kit.logos.filter { it.fileName !in used }.forEach { File(logosDir, it.fileName).delete() }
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

    /** Every kit and which is on, for a backup. */
    internal fun asText(): String = ProjectJson.json.encodeToString(serializer, state.value)

    /**
     * Adds the kits in [text] (from a backup, its logo pictures in [logosFrom]) that aren't here yet;
     * the ones here stay as they are. The backup's active kit is turned on only when there were no
     * kits here. Returns how many were added.
     */
    @Synchronized
    internal fun addMissing(text: String, logosFrom: File): Int {
        val backup = runCatching { ProjectJson.json.decodeFromString(serializer, text) }.getOrNull() ?: return 0
        val here = state.value.kits.map { it.id }.toSet()
        val new = backup.kits.filter { it.id !in here }.distinctBy { it.id }
        if (new.isEmpty()) return 0
        new.flatMap { it.logos }.filter { it.fileName.isSafeName() }.forEach { logo ->
            val from = File(logosFrom, logo.fileName)
            val to = logoFile(logo)
            if (from.isFile && !to.exists()) from.copyTo(to)
        }
        update { s -> s.copy(kits = s.kits + new, activeId = if (here.isEmpty()) backup.activeId?.takeIf { id -> new.any { it.id == id } } else s.activeId) }
        return new.size
    }

    private fun update(change: (BrandKitFile) -> BrandKitFile) {
        val next = change(state.value)
        write(next)
        state.value = next
        kitsFlow.value = next.kits
        activeFlow.value = next.kits.firstOrNull { it.id == next.activeId }
    }

    /** The kits as last saved; when that file is damaged, as they were one save earlier. */
    private fun read(): BrandKitFile =
        AtomicFiles.readKept(file) { ProjectJson.json.decodeFromString(serializer, it) } ?: BrandKitFile()

    private fun write(content: BrandKitFile) =
        AtomicFiles.writeKept(file, ProjectJson.json.encodeToString(serializer, content))
}
