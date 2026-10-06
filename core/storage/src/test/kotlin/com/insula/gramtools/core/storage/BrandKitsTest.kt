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
    fun firstKitBecomesActiveAndKitsSurviveRestart() {
        val store = BrandKits(tmp.root)
        assertNull(store.active.value)
        val kit = BrandKit(name = "Clinic", colors = BrandKit.DefaultColors + (ColorRole.PRIMARY to Color.fromHex("#FF0F766E")))
        store.save(kit)
        assertEquals(kit, store.active.value)
        store.save(BrandKit(name = "Personal"))
        val reopened = BrandKits(tmp.root)
        assertEquals(listOf("Clinic", "Personal"), reopened.kits.value.map { it.name })
        assertEquals(Color.fromHex("#FF0F766E"), reopened.active.value!!.colors[ColorRole.PRIMARY])
    }

    @Test
    fun deletingTheActiveKitActivatesTheNextAndRemovesItsLogos() {
        val store = BrandKits(tmp.root)
        val logo = store.addLogoFile(byteArrayOf(1, 2, 3), "png", 10, 10)
        val a = BrandKit(name = "A", logos = listOf(logo))
        val b = BrandKit(name = "B")
        store.save(a)
        store.save(b)
        assertTrue(store.logoFile(logo).isFile)
        store.delete(a.id)
        assertFalse(store.logoFile(logo).exists())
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
}
