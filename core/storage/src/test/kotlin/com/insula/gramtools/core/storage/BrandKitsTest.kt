package com.insula.gramtools.core.storage

import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.ColorRole
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BrandKitsTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun kitsAreOptionalAndSurviveRestart() {
        val store = BrandKits(tmp.root)
        assertNull(store.active.value)
        val kit = BrandKit(name = "Clinic", colors = BrandKit.DefaultColors + (ColorRole.PRIMARY to Color.fromHex("#FF0F766E")))
        store.save(kit)
        assertNull(store.active.value, "making a kit doesn't turn it on")
        store.setActive(kit.id)
        assertEquals(kit, store.active.value)
        store.save(BrandKit(name = "Personal"))
        val reopened = BrandKits(tmp.root)
        assertEquals(listOf("Clinic", "Personal"), reopened.kits.value.map { it.name })
        assertEquals(Color.fromHex("#FF0F766E"), reopened.active.value!!.colors[ColorRole.PRIMARY])
    }

    @Test
    fun aDamagedFileFallsBackToTheSaveBeforeAndIsNeverWrittenOver() {
        val store = BrandKits(tmp.root)
        store.save(BrandKit(name = "Clinic"))
        store.save(BrandKit(name = "Personal"))
        val file = java.io.File(tmp.root, "brand/kits.json")
        file.writeText(file.readText().dropLast(40))
        val reopened = BrandKits(tmp.root)
        assertEquals(listOf("Clinic"), reopened.kits.value.map { it.name })
        assertTrue(java.io.File(tmp.root, "brand/kits.json.damaged").isFile, "the damaged file is kept")
        // The next save works, and the good copy is still the one behind it.
        reopened.save(BrandKit(name = "New"))
        file.writeText("not a file any more")
        assertEquals(listOf("Clinic"), BrandKits(tmp.root).kits.value.map { it.name }.take(1))
    }

    @Test
    fun deletingTheActiveKitTurnsKitsOffAndRemovesItsLogos() {
        val store = BrandKits(tmp.root)
        val logo = store.addLogoFile(byteArrayOf(1, 2, 3), "png", 10, 10)
        val a = BrandKit(name = "A", logos = listOf(logo))
        val b = BrandKit(name = "B")
        store.save(a)
        store.save(b)
        store.setActive(a.id)
        assertTrue(store.logoFile(logo).isFile)
        store.delete(a.id)
        assertFalse(store.logoFile(logo).exists())
        assertNull(store.active.value)
        store.setActive(b.id)
        assertEquals(b, store.active.value)
        store.setActive(null)
        assertNull(BrandKits(tmp.root).active.value)
    }

    @Test
    fun brandColorsListRolesFirst() {
        val kit = BrandKit(name = "K", swatches = listOf(Color.fromHex("#FFE11D48")))
        assertEquals(6, kit.allColors.size)
        assertEquals(BrandKit.DefaultColors[ColorRole.PRIMARY], kit.allColors.first())
    }

    @Test
    fun olderKitsBecomeNamedColorsAndPaletteRolesWin() {
        val old = BrandKit(name = "K", swatches = listOf(Color.fromHex("#FFE11D48")))
        assertEquals(6, old.namedColors.size)
        assertEquals("Primary", old.namedColors.first().name)
        val void = BrandColor(name = "VOID", paint = com.insula.gramtools.core.model.Fill.Solid(Color.fromHex("#FF0D1114")), note = "Every slide background", role = ColorRole.BACKGROUND)
        val kit = old.copy(palette = listOf(void))
        assertEquals(Color.fromHex("#FF0D1114"), kit.roleColor(ColorRole.BACKGROUND))
        assertEquals(listOf(void), kit.namedColors)
    }

    @Test
    fun paletteWithGradientsSurvivesSaving() {
        val store = BrandKits(tmp.root)
        val g = com.insula.gramtools.core.model.Fill.LinearGradient(
            listOf(com.insula.gramtools.core.model.GradientStop(0f, Color.fromHex("#FF7E9BFF")), com.insula.gramtools.core.model.GradientStop(1f, Color.fromHex("#FFC49BE8"))), 0f,
        )
        val kit = BrandKit(name = "Neuro", palette = listOf(BrandColor(name = "DUOTONE", paint = g, note = "Shadows to highlights")))
        store.save(kit)
        assertEquals(g, BrandKits(tmp.root).kits.value.single().palette.single().paint)
    }

    @Test
    fun aCopyOfAKitKeepsItsLogoWhenTheOriginalGoes() {
        val store = BrandKits(tmp.root)
        val logo = store.addLogoFile(byteArrayOf(1, 2, 3), "png", 10, 10)
        val a = BrandKit(name = "A", logos = listOf(logo))
        val copy = a.copy(id = "copy", name = "A copy")
        store.save(a)
        store.save(copy)
        store.delete(a.id)
        assertTrue(store.logoFile(logo).isFile, "the copy still needs it")
        store.delete(copy.id)
        assertFalse(store.logoFile(logo).exists())
    }
}
