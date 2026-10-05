package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.artboardBounds
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.AssetType
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.Rect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class AddImagesTest {
    @Test
    fun fitsInto60PercentKeepingProportionsAndCascades() {
        val wide = Asset("w", AssetType.IMAGE, "w.jpg", "w", 4000, 3000)
        val tall = Asset("t", AssetType.IMAGE, "t.jpg", "t", 3000, 6000)
        val p = Edits.addImages(listOf(wide, tall), Rect(0f, 0f, 1000f, 1000f), listOf("a", "b")).apply(project())
        assertEquals(setOf("w", "t"), p.assets.keys)
        assertClose(Rect(200f, 275f, 800f, 725f), p.artboardBounds("a")) // 600×450 centered
        assertClose(Rect(390f, 240f, 690f, 840f), p.artboardBounds("b")) // 300×600, cascaded 40 px
        assertEquals("t", (p.layers[1] as ImageNode).assetId)
        val none = project()
        assertSame(none, Edits.addImages(emptyList(), Rect(0f, 0f, 1f, 1f), emptyList()).apply(none))
    }
}
