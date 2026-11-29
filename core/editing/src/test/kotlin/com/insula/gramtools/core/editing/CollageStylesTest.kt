package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.AssetType
import com.insula.gramtools.core.model.CollageNode
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.ProjectJson
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.Vec2
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CollageStylesTest {
    private val photo = Asset("a", AssetType.IMAGE, "a.jpg", "a", 4000, 3000)
    private val p = CollageEdits.create("c", Vec2(540f, 540f), Size(1000f, 1000f), CollageLayouts.byId("grid-2x2")!!.layout, listOf(photo)).apply(project())

    private fun c(q: com.insula.gramtools.core.model.Project) = q.findNode("c") as CollageNode

    @Test
    fun everyStyleAppliesSavesAndKeepsPhotosUndistorted() {
        assertEquals(CollageStyles.all.size, CollageStyles.all.map { it.id }.toSet().size)
        assertTrue(CollageStyles.all.size >= 10)
        CollageStyles.all.forEach { st ->
            val q = CollageStyles.apply("c", st).apply(p)
            val styled = c(q)
            assertEquals(st.id, styled.style)
            assertEquals(q, ProjectJson.decode(ProjectJson.encode(q)), "${st.id} saves")
            // The photo still covers its cell: crop proportions match the cell's (with the 4:3 photo).
            val f = styled.cellFrame(0)
            val crop = styled.cells[0].crop
            assertEquals(f.width / f.height, (crop.width * 4000f) / (crop.height * 3000f), 0.02f, st.id)
        }
    }

    @Test
    fun stylesOfferTheirOwnSettings() {
        assertEquals(emptyList(), CollageStyles.byId("seamless")!!.knobs)
        assertTrue(CollageStyles.byId("polaroid")!!.knobs.any { it.label == "Scatter" })
        assertTrue(CollageStyles.byId("backdrop")!!.knobs.any { it.label == "Backdrop blur" })
        CollageStyles.all.forEach { st ->
            val styled = c(CollageStyles.apply("c", st).apply(p))
            st.knobs.forEach { k ->
                when (k) {
                    is Knob.Slider -> {
                        val v = k.range.start + (k.range.endInclusive - k.range.start) * 0.4f
                        assertEquals(v, k.get(k.set(styled, v)), (k.range.endInclusive - k.range.start) * 0.01f, "${st.id} ${k.label}")
                    }
                    is Knob.Paint -> k.set(styled, Fill.Solid(Color.Black))
                    is Knob.Angle -> Unit
                    is Knob.Choice -> Unit
                }
            }
        }
    }

    @Test
    fun scatterTiltsCellsAndBackdropUsesAPhoto() {
        val pol = c(CollageStyles.apply("c", CollageStyles.byId("polaroid")!!).apply(p))
        assertTrue(pol.laidOutCells().any { it.transform.rotation.value != 0f })
        assertTrue(pol.cellForDrawing(0).border != null)
        val back = c(CollageStyles.apply("c", CollageStyles.byId("backdrop")!!).apply(p))
        assertEquals("a", (back.background as Fill.ImageFill).assetId)
    }
}
