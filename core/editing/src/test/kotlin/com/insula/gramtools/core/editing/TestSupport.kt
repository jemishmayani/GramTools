package com.insula.gramtools.core.editing

import com.insula.gramtools.core.model.Animatable
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.GroupNode
import com.insula.gramtools.core.model.Node
import com.insula.gramtools.core.model.PixelSize
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ProjectKind
import com.insula.gramtools.core.model.Rect
import com.insula.gramtools.core.model.ShapeNode
import com.insula.gramtools.core.model.ShapeType
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.Slide
import com.insula.gramtools.core.model.Transform
import com.insula.gramtools.core.model.Vec2
import kotlin.math.abs
import kotlin.test.assertTrue

fun project(layers: List<Node> = emptyList(), slides: Int = 1, slide: PixelSize = PixelSize(1080, 1080)) = Project(
    id = "p", name = "T", createdAt = 0, updatedAt = 0,
    kind = if (slides > 1) ProjectKind.CAROUSEL else ProjectKind.POST,
    slideSize = slide,
    slides = List(slides) { Slide("s$it") },
    background = Fill.Solid(Color.White),
    layers = layers,
)

fun rect(
    id: String, x: Float, y: Float, w: Float, h: Float,
    rotation: Float = 0f, scale: Vec2 = Vec2.One, pivot: Vec2 = Vec2.Center,
    type: ShapeType = ShapeType.RECT, corner: Float = 0f,
    hidden: Boolean = false, locked: Boolean = false,
) = ShapeNode(
    id = id, size = Size(w, h), shape = type, cornerRadius = corner, hidden = hidden, locked = locked,
    transform = Transform(position = Animatable(Vec2(x, y)), rotation = Animatable(rotation), scale = Animatable(scale), pivot = pivot),
    fill = Fill.Solid(Color.Black),
)

fun group(id: String, x: Float, y: Float, w: Float, h: Float, children: List<Node>, rotation: Float = 0f, scale: Vec2 = Vec2.One) =
    GroupNode(
        id = id, size = Size(w, h), children = children,
        transform = Transform(position = Animatable(Vec2(x, y)), rotation = Animatable(rotation), scale = Animatable(scale)),
    )

fun close(a: Float, b: Float, eps: Float = 0.01f) = abs(a - b) <= eps

fun assertClose(expected: Float, actual: Float, eps: Float = 0.01f, what: String = "") =
    assertTrue(close(expected, actual, eps), "$what expected $expected but was $actual")

fun assertClose(expected: Vec2, actual: Vec2, eps: Float = 0.01f, what: String = "") =
    assertTrue(close(expected.x, actual.x, eps) && close(expected.y, actual.y, eps), "$what expected $expected but was $actual")

fun assertClose(expected: Rect, actual: Rect?, eps: Float = 0.01f, what: String = "") {
    requireNotNull(actual) { "$what: no bounds" }
    assertTrue(
        close(expected.left, actual.left, eps) && close(expected.top, actual.top, eps) &&
            close(expected.right, actual.right, eps) && close(expected.bottom, actual.bottom, eps),
        "$what expected $expected but was $actual",
    )
}
