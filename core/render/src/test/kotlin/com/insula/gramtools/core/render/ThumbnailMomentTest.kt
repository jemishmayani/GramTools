package com.insula.gramtools.core.render

import com.insula.gramtools.core.model.Animatable
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.LayerAnimation
import com.insula.gramtools.core.model.PixelSize
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ProjectKind
import com.insula.gramtools.core.model.ShapeNode
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.Slide
import com.insula.gramtools.core.model.Timeline
import com.insula.gramtools.core.model.Transform
import com.insula.gramtools.core.model.Vec2
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals

/** A Reel's picture on Home is its cover, not whatever is on top. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ThumbnailMomentTest {
    private val colors = listOf("#FFFF0000", "#FF00FF00", "#FF0000FF").map(Color::fromHex)

    private fun reel(coverMs: Long) = Project(
        id = "p", name = "T", createdAt = 0, updatedAt = 0, kind = ProjectKind.REEL, slideSize = PixelSize(90, 160),
        slides = listOf(Slide("s")), background = Fill.Solid(Color.White), timeline = Timeline(durationMs = 6_000), coverMs = coverMs,
        layers = colors.mapIndexed { i, c ->
            ShapeNode(
                id = "l$i", size = Size(90f, 160f), fill = Fill.Solid(c), transform = Transform(position = Animatable(Vec2(45f, 80f))),
                animation = LayerAnimation(startMs = i * 2_000L, endMs = if (i == 2) null else (i + 1) * 2_000L),
            )
        },
    )

    @Test
    fun itShowsTheCoversMoment() {
        for ((cover, color) in listOf(0L to colors[0], 2_500L to colors[1], 5_000L to colors[2])) {
            val b = Thumbnails.render(reel(cover), widthPx = 90)
            assertEquals(Integer.toHexString(color.argb), Integer.toHexString(b.getPixel(45, 80)), "cover at $cover")
        }
    }
}
