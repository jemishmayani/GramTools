package com.insula.gramtools.core.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.float
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class V5Test {
    @Test
    fun photoBlurMovesIntoTheBlurEffect() {
        val v4 = Json.parseToJsonElement(
            """{"layers":[{"type":"image","adjust":{"brightness":0.2,"blur":12.0}},{"type":"image","adjust":{"blur":0.0}}]}""",
        ) as JsonObject
        val v5 = moveImageBlur(v4).jsonObject
        val first = v5["layers"]!!.jsonArray[0].jsonObject
        assertTrue("blur" !in first["adjust"]!!.jsonObject) // the old field is removed
        assertEquals(0.2f, first["adjust"]!!.jsonObject["brightness"]!!.jsonPrimitive.float)
        assertEquals("SOFT", first["blur"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals(12f, first["blur"]!!.jsonObject["amount"]!!.jsonPrimitive.float)
        // No blur: nothing added, and the old field is still removed.
        assertTrue("blur" !in v5["layers"]!!.jsonArray[1].jsonObject)
        assertTrue("blur" !in v5["layers"]!!.jsonArray[1].jsonObject["adjust"]!!.jsonObject)
    }

    @Test
    fun newFieldsRoundTrip() {
        val img = ImageNode(
            id = "i", assetId = "a", size = Size(100f, 100f),
            transform = Transform(position = Animatable(Vec2(50f, 50f))),
            mask = MaskShape.STAR, maskSides = 7, maskInner = 0.3f, aspectLocked = true,
            blur = BlurEffect(BlurType.TILT_SHIFT, 20f, focusSize = 0.4f),
            border = Border(4f, Color.Black, fill = Fill.SweepGradient(listOf(GradientStop(0f, Color.White), GradientStop(1f, Color.Black)))),
        )
        val p = Project(
            id = "p", name = "v5", createdAt = 0, updatedAt = 0, kind = ProjectKind.POST,
            slideSize = PixelSize(100, 100), slides = listOf(Slide("s")),
            background = Fill.LinearGradient(listOf(GradientStop(0f, Color.White), GradientStop(0.5f, Color.Black), GradientStop(1f, Color.White)), 45f, reflect = true),
            layers = listOf(img),
        )
        assertEquals(p, ProjectJson.decode(ProjectJson.encode(p)))
    }

    @Test
    fun maskOutlinesHaveTheRightCorners() {
        assertEquals(3, MaskGeometry.polygon(100f, 100f, 3).size)
        assertEquals(12, MaskGeometry.polygon(100f, 100f, 40).size) // capped
        val star = MaskGeometry.star(100f, 100f, 5, 0.5f)
        assertEquals(10, star.size)
        assertEquals(Vec2(50f, 0f), star[0]) // first tip points straight up
    }

    @Test
    fun textBackgroundPerSidePadding() {
        val bg = TextBackground(Color.White, padding = 10f, paddingLeft = 40f)
        assertEquals(40f, bg.left)
        assertEquals(10f, bg.right)
        assertEquals(Fill.Solid(Color.White), bg.paint)
    }
}
