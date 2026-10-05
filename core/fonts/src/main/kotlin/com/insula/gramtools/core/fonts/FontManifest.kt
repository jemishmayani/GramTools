package com.insula.gramtools.core.fonts

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

enum class FontCategory(val label: String) {
    SANS("Sans"), SERIF("Serif"), DISPLAY("Display"), HANDWRITING("Handwriting"), MONO("Mono")
}

/** The bundled font library, described by assets/fonts/fonts.json. */
@Serializable
data class FontManifest(val families: List<BundledFamily>) {
    fun family(id: String): BundledFamily? = families.firstOrNull { it.id == id }

    companion object {
        /** Licenses that allow bundling fonts in a closed-source commercial app. */
        val AllowedLicenses = setOf("OFL-1.1", "Apache-2.0")

        private val json = Json { ignoreUnknownKeys = false }

        fun parse(text: String): FontManifest = json.decodeFromString(serializer(), text)
    }
}

@Serializable
data class BundledFamily(
    val id: String,
    val name: String,
    val category: FontCategory,
    val license: String,
    val copyright: String,
    val source: String,
    val licenseFile: String,
    val files: List<BundledFile>,
) {
    /** Weights a user can pick: every 100 within a variable font's range, or each static file. */
    val weights: List<Int>
        get() = files.flatMap { f ->
            if (f.variable) (100..900 step 100).filter { it in f.minWeight..f.maxWeight } else listOf(f.weight)
        }.distinct().sorted()

    /** The file that best renders [weight]: the variable file if there is one, else the nearest weight. */
    fun fileFor(weight: Int): BundledFile =
        files.firstOrNull { it.variable } ?: files.minBy { kotlin.math.abs(it.weight - weight) }
}

@Serializable
data class BundledFile(
    /** Path under assets/fonts/. */
    val asset: String,
    val weight: Int = 400,
    val variable: Boolean = false,
    val minWeight: Int = 0,
    val maxWeight: Int = 0,
)
