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
}
