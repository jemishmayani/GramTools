package com.insula.gramtools.core.fonts

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Guards the licensing rules agreed in Phase 0: every bundled font is listed and allowed. */
class FontManifestTest {
    private val dir = File("src/main/assets/fonts")
    private val manifest = FontManifest.parse(File(dir, "fonts.json").readText())

    @Test
    fun everyFamilyHasAnAllowedLicenseAndItsFiles() {
        assertTrue(manifest.families.size >= 90, "expected a curated library of about 90 families")
        for (f in manifest.families) {
            assertTrue(f.license in FontManifest.AllowedLicenses, "${f.name}: license ${f.license} is not allowed")
            assertTrue(File(dir, f.licenseFile).length() > 100, "${f.name}: license text missing")
            assertTrue(f.copyright.isNotBlank() || f.license == "Apache-2.0", "${f.name}: copyright missing")
            assertTrue(f.files.isNotEmpty(), "${f.name}: no files")
            f.files.forEach { assertTrue(File(dir, it.asset).length() > 1000, "${f.name}: ${it.asset} missing") }
        }
    }

    @Test
    fun everyBundledFontFileIsInTheManifest() {
        val listed = manifest.families.flatMap { f -> f.files.map { it.asset } }.toSet()
        val onDisk = dir.walkTopDown().filter { it.isFile && it.extension.lowercase() in setOf("ttf", "otf") }
            .map { it.relativeTo(dir).invariantSeparatorsPath }.toSet()
        assertEquals(emptySet(), onDisk - listed, "font files not declared in fonts.json")
    }

    @Test
    fun idsAreUniqueAndCategoriesCovered() {
        assertEquals(manifest.families.size, manifest.families.map { it.id }.toSet().size)
        assertEquals(FontCategory.entries.toSet(), manifest.families.map { it.category }.toSet())
    }

    @Test
    fun weightsAndFileChoice() {
        val montserrat = manifest.family("montserrat")!!
        assertEquals((100..900 step 100).toList(), montserrat.weights)
        val poppins = manifest.family("poppins")!!
        assertEquals(700, poppins.fileFor(680).weight) // nearest static weight
        assertTrue(poppins.weights.containsAll(listOf(400, 700)))
    }
}
