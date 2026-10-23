package com.insula.gramtools.core.editing

import com.insula.gramtools.core.model.CellArea
import com.insula.gramtools.core.model.CollageLayout

/** A built-in collage arrangement with a name for the picker. */
class CollageLayoutChoice(val name: String, val layout: CollageLayout) {
    val photos: Int get() = layout.areas.size
}

/** The built-in collage layouts for 2–9 photos. Each tiles its area exactly (tested). */
object CollageLayouts {
    private const val THIRD = 1f / 3f
    private const val TWO_THIRDS = 2f / 3f

    private fun c(c0: Int, r0: Int, c1: Int, r1: Int) = CellArea(c0, r0, c1, r1)

    /** [cols] × [rows] equal cells, left to right, top to bottom. */
    private fun grid(id: String, cols: Int, rows: Int) = CollageLayout(
        id,
        columns = (1 until cols).map { it.toFloat() / cols },
        rows = (1 until rows).map { it.toFloat() / rows },
        areas = (0 until rows).flatMap { r -> (0 until cols).map { col -> c(col, r, col + 1, r + 1) } },
    )

    val all: List<CollageLayoutChoice> = listOf(
        // 2 photos
        CollageLayoutChoice("Side by side", grid("two-cols", 2, 1)),
        CollageLayoutChoice("Stacked", grid("two-rows", 1, 2)),
        CollageLayoutChoice("Wide and narrow", CollageLayout("two-wide-left", columns = listOf(0.65f), areas = listOf(c(0, 0, 1, 1), c(1, 0, 2, 1)))),
        CollageLayoutChoice("Tall and short", CollageLayout("two-tall-top", rows = listOf(0.65f), areas = listOf(c(0, 0, 1, 1), c(0, 1, 1, 2)))),
        // 3 photos
        CollageLayoutChoice("Three columns", grid("three-cols", 3, 1)),
        CollageLayoutChoice("Three rows", grid("three-rows", 1, 3)),
        CollageLayoutChoice("Big left", CollageLayout("big-left-two", columns = listOf(0.6f), rows = listOf(0.5f), areas = listOf(c(0, 0, 1, 2), c(1, 0, 2, 1), c(1, 1, 2, 2)))),
        CollageLayoutChoice("Big right", CollageLayout("big-right-two", columns = listOf(0.4f), rows = listOf(0.5f), areas = listOf(c(0, 0, 1, 1), c(0, 1, 1, 2), c(1, 0, 2, 2)))),
        CollageLayoutChoice("Big top", CollageLayout("big-top-two", columns = listOf(0.5f), rows = listOf(0.6f), areas = listOf(c(0, 0, 2, 1), c(0, 1, 1, 2), c(1, 1, 2, 2)))),
        CollageLayoutChoice("Big bottom", CollageLayout("big-bottom-two", columns = listOf(0.5f), rows = listOf(0.4f), areas = listOf(c(0, 0, 1, 1), c(1, 0, 2, 1), c(0, 1, 2, 2)))),
        // 4 photos
        CollageLayoutChoice("Grid", grid("grid-2x2", 2, 2)),
        CollageLayoutChoice("Big left, three", CollageLayout("big-left-three", columns = listOf(0.6f), rows = listOf(THIRD, TWO_THIRDS),
            areas = listOf(c(0, 0, 1, 3), c(1, 0, 2, 1), c(1, 1, 2, 2), c(1, 2, 2, 3)))),
        CollageLayoutChoice("Big top, three", CollageLayout("big-top-three", columns = listOf(THIRD, TWO_THIRDS), rows = listOf(0.6f),
            areas = listOf(c(0, 0, 3, 1), c(0, 1, 1, 2), c(1, 1, 2, 2), c(2, 1, 3, 2)))),
        CollageLayoutChoice("Three and wide", CollageLayout("three-plus-wide", columns = listOf(THIRD, TWO_THIRDS), rows = listOf(0.5f),
            areas = listOf(c(0, 0, 1, 1), c(1, 0, 2, 1), c(2, 0, 3, 1), c(0, 1, 3, 2)))),
        CollageLayoutChoice("Staggered", CollageLayout("staggered-4", columns = listOf(0.5f), rows = listOf(0.4f, 0.6f),
            areas = listOf(c(0, 0, 1, 2), c(1, 0, 2, 1), c(0, 2, 1, 3), c(1, 1, 2, 3)))),
        CollageLayoutChoice("Four columns", grid("four-cols", 4, 1)),
        // 5 photos
        CollageLayoutChoice("Three over two", CollageLayout("rows-3-2", columns = listOf(THIRD, 0.5f, TWO_THIRDS), rows = listOf(0.5f),
            areas = listOf(c(0, 0, 1, 1), c(1, 0, 3, 1), c(3, 0, 4, 1), c(0, 1, 2, 2), c(2, 1, 4, 2)))),
        CollageLayoutChoice("Big left, four", CollageLayout("big-left-four", columns = listOf(0.5f, 0.75f), rows = listOf(0.5f),
            areas = listOf(c(0, 0, 1, 2), c(1, 0, 2, 1), c(2, 0, 3, 1), c(1, 1, 2, 2), c(2, 1, 3, 2)))),
        CollageLayoutChoice("Big top, four", CollageLayout("big-top-four", columns = listOf(0.25f, 0.5f, 0.75f), rows = listOf(0.6f),
            areas = listOf(c(0, 0, 4, 1), c(0, 1, 1, 2), c(1, 1, 2, 2), c(2, 1, 3, 2), c(3, 1, 4, 2)))),
        CollageLayoutChoice("Magazine", CollageLayout("magazine-5", columns = listOf(0.55f), rows = listOf(0.35f, 0.65f),
            areas = listOf(c(0, 0, 1, 2), c(1, 0, 2, 1), c(1, 1, 2, 2), c(0, 2, 1, 3), c(1, 2, 2, 3)))),
        // 6 photos
        CollageLayoutChoice("Grid 3 × 2", grid("grid-3x2", 3, 2)),
        CollageLayoutChoice("Grid 2 × 3", grid("grid-2x3", 2, 3)),
        CollageLayoutChoice("Big corner", CollageLayout("big-corner-five", columns = listOf(THIRD, TWO_THIRDS), rows = listOf(THIRD, TWO_THIRDS),
            areas = listOf(c(0, 0, 2, 2), c(2, 0, 3, 1), c(2, 1, 3, 2), c(0, 2, 1, 3), c(1, 2, 2, 3), c(2, 2, 3, 3)))),
        // 7 photos
        CollageLayoutChoice("Big left, six", CollageLayout("big-left-six", columns = listOf(0.5f, 0.75f), rows = listOf(THIRD, TWO_THIRDS),
            areas = listOf(c(0, 0, 1, 3), c(1, 0, 2, 1), c(2, 0, 3, 1), c(1, 1, 2, 2), c(2, 1, 3, 2), c(1, 2, 2, 3), c(2, 2, 3, 3)))),
        CollageLayoutChoice("Three, wide, three", CollageLayout("rows-3-1-3", columns = listOf(THIRD, TWO_THIRDS), rows = listOf(0.3f, 0.7f),
            areas = listOf(c(0, 0, 1, 1), c(1, 0, 2, 1), c(2, 0, 3, 1), c(0, 1, 3, 2), c(0, 2, 1, 3), c(1, 2, 2, 3), c(2, 2, 3, 3)))),
        // 8 photos
        CollageLayoutChoice("Grid 4 × 2", grid("grid-4x2", 4, 2)),
        CollageLayoutChoice("Grid 2 × 4", grid("grid-2x4", 2, 4)),
        // 9 photos
        CollageLayoutChoice("Grid 3 × 3", grid("grid-3x3", 3, 3)),
        CollageLayoutChoice("Mosaic", CollageLayout("mosaic-9", columns = listOf(0.25f, 0.5f, 0.75f), rows = listOf(THIRD, TWO_THIRDS),
            areas = listOf(
                c(0, 0, 2, 2), c(2, 0, 3, 1), c(3, 0, 4, 1), c(2, 1, 3, 2), c(3, 1, 4, 2),
                c(0, 2, 1, 3), c(1, 2, 2, 3), c(2, 2, 3, 3), c(3, 2, 4, 3),
            ))),
    )

    fun byId(id: String): CollageLayoutChoice? = all.firstOrNull { it.layout.id == id }

    /** Layouts for exactly [photos] photos (all layouts when 0). */
    fun forPhotos(photos: Int): List<CollageLayoutChoice> = if (photos <= 0) all else all.filter { it.photos == photos }
}
