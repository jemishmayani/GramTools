package com.insula.gramtools.core.fonts

import android.content.res.AssetManager
import android.graphics.Typeface
import java.util.concurrent.ConcurrentHashMap

/**
 * The bundled fonts: the manifest plus a typeface cache, so each font and weight is loaded once.
 * Thread-safe; typefaces may be requested from rendering and thumbnail threads.
 */
class FontLibrary(private val assets: AssetManager) {

    val manifest: FontManifest by lazy {
        FontManifest.parse(assets.open("$DIR/fonts.json").bufferedReader().use { it.readText() })
    }

    private val cache = ConcurrentHashMap<String, Typeface>()

    /** A typeface for the bundled [familyId] at [weight], or null if the family doesn't exist. */
    fun typeface(familyId: String, weight: Int, italic: Boolean = false): Typeface? {
        val family = manifest.family(familyId) ?: return null
        val file = family.fileFor(weight)
        val effective = if (file.variable) weight.coerceIn(file.minWeight, file.maxWeight) else file.weight
        val key = "${file.asset}:$effective:$italic"
        cache[key]?.let { return it }
        val made = runCatching {
            val builder = Typeface.Builder(assets, "$DIR/${file.asset}").setWeight(effective).setItalic(italic)
            if (file.variable) builder.setFontVariationSettings("'wght' $effective")
            builder.build()
        }.getOrNull() ?: return null
        cache[key] = made
        return made
    }

    fun licenseText(family: BundledFamily): String =
        runCatching { assets.open("$DIR/${family.licenseFile}").bufferedReader().use { it.readText() } }.getOrDefault("")

    companion object {
        const val DIR = "fonts"
    }
}
