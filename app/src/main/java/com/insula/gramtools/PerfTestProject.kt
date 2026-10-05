package com.insula.gramtools

import com.insula.gramtools.core.model.Animatable
import com.insula.gramtools.core.model.CanvasFormat
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.NewProjects
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ShapeNode
import com.insula.gramtools.core.model.ShapeType
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.Transform
import com.insula.gramtools.core.model.Vec2
import com.insula.gramtools.core.model.newId
import kotlin.random.Random

/** A 4:5 post with 50 varied shapes, for the Phase 1 performance check. */
object PerfTestProject {
    fun create(nowMs: Long, count: Int = 50): Project {
        val random = Random(42) // same layout every time
        val palette = listOf("#FF4F7CFF", "#FFE11D48", "#FFFACC15", "#FF0F766E", "#FF7C3AED", "#FF111111").map(Color::fromHex)
        val base = NewProjects.format(CanvasFormat.PORTRAIT, nowMs, name = "Performance test ($count shapes)")
        val shapes = List(count) { i ->
            val w = 60f + random.nextFloat() * 260f
            ShapeNode(
                id = newId(),
                name = "Shape ${i + 1}",
                shape = if (i % 3 == 0) ShapeType.ELLIPSE else ShapeType.RECT,
                size = Size(w, 60f + random.nextFloat() * 260f),
                cornerRadius = if (i % 4 == 1) 24f else 0f,
                transform = Transform(
                    position = Animatable(Vec2(random.nextFloat() * 1080f, random.nextFloat() * 1350f)),
                    rotation = Animatable(if (i % 5 == 0) random.nextFloat() * 90f else 0f),
                ),
                opacity = Animatable(if (i % 6 == 0) 0.6f else 1f),
                fill = Fill.Solid(palette[i % palette.size]),
            )
        }
        return base.copy(layers = shapes)
    }

    /** A 4:5 post with [count] text layers in varied fonts and effects, for the Phase 3 typing check. */
    fun createText(nowMs: Long, count: Int = 20): Project {
        val fonts = listOf("inter", "anton", "playfairdisplay", "montserrat", "greatvibes", "bebasneue", "poppins", "dmserifdisplay", "caveat", "spacegrotesk")
        val base = NewProjects.format(CanvasFormat.PORTRAIT, nowMs, name = "Performance test ($count texts)")
        val texts = List(count) { i ->
            val size = 36f + (i % 5) * 14f
            com.insula.gramtools.core.model.TextNode(
                id = newId(),
                name = "Text ${i + 1}",
                size = Size(900f, size * 1.2f * 2),
                transform = Transform(position = Animatable(Vec2(540f, 70f + i * 62f))),
                text = "Sample line ${i + 1}\nsecond line",
                style = com.insula.gramtools.core.model.TypeStyle(
                    font = com.insula.gramtools.core.model.FontRef(family = fonts[i % fonts.size]),
                    size = size,
                    fill = Fill.Solid(Color.fromHex(if (i % 2 == 0) "#FF141418" else "#FF2F6BFF")),
                    shadow = if (i % 4 == 0) com.insula.gramtools.core.model.Shadow(Color.fromHex("#55000000"), blur = 8f, offset = Vec2(0f, 4f)) else null,
                    stroke = if (i % 5 == 1) com.insula.gramtools.core.model.Border(3f, Color.White) else null,
                ),
            )
        }
        return base.copy(layers = texts)
    }
}
