package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.AssetType
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.MaskShape
import com.insula.gramtools.core.model.TextNode
import com.insula.gramtools.core.model.Vec2
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlaceholderTest {
    private val measure = TextHeight { it.style.size * 1.2f }

    @Test
    fun fillingAPhotoSpotKeepsItsLookAndPlace() {
        val spot = ImageEdits.photoSpot(Vec2(500f, 500f), 400f, id = "s").copy(
            mask = MaskShape.ELLIPSE,
            border = com.insula.gramtools.core.model.Border(12f, com.insula.gramtools.core.model.Color.White),
            shadow = com.insula.gramtools.core.model.Shadow(com.insula.gramtools.core.model.Color.Black, blur = 30f),
        )
        assertTrue(spot.placeholder)
        val asset = Asset("a", AssetType.IMAGE, "a.jpg", "a", 1200, 800)
        val filled = ImageEdits.replace("s", asset).apply(project(listOf(spot))).findNode("s") as ImageNode
        assertFalse(filled.placeholder)
        assertEquals("a", filled.assetId)
        assertEquals(MaskShape.ELLIPSE, filled.mask) // mask kept
        assertEquals(spot.transform, filled.transform) // same place and size
        assertEquals(spot.size, filled.size)
        assertEquals(spot.border, filled.border) // border kept
        assertEquals(spot.shadow, filled.shadow) // shadow kept
    }

    @Test
    fun typingReplacesSampleText() {
        val t = TextEdits.newText(Vec2(500f, 500f), 600f, 40f, measure, id = "t")
        val p = TextEdits.setPlaceholder(listOf("t"), true).apply(project(listOf(t)))
        assertTrue((p.findNode("t") as TextNode).placeholder)
        val typed = TextEdits.setText("t", "My launch", measure).apply(p).findNode("t") as TextNode
        assertFalse(typed.placeholder)
        assertEquals("My launch", typed.text)
    }
}
