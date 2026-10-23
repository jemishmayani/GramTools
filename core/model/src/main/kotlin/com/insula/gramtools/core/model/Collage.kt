package com.insula.gramtools.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Where one collage cell sits on the layout's grid: from grid line [col0] to [col1] across and
 * [row0] to [row1] down. Line 0 is the left/top edge; the last line is the right/bottom edge.
 */
@Serializable
data class CellArea(val col0: Int, val row0: Int, val col1: Int, val row1: Int) {
    init {
        require(col0 >= 0 && row0 >= 0 && col1 > col0 && row1 > row0) { "A cell must span at least one column and row" }
    }
}

/**
 * A collage arrangement (v17): inner grid lines as 0..1 fractions of the area, increasing
 * ([columns] are vertical lines, [rows] horizontal), and each cell's span. Dragging a divider moves
 * a line. [id] names the built-in layout it came from.
 */
@Serializable
data class CollageLayout(
    val id: String,
    val columns: List<Float> = emptyList(),
    val rows: List<Float> = emptyList(),
    val areas: List<CellArea>,
) {
    init {
        require(areas.isNotEmpty()) { "A layout needs at least one cell" }
        require(columns.all { it > 0f && it < 1f } && columns.zipWithNext().all { (a, b) -> a < b }) { "Column lines must increase within 0..1" }
        require(rows.all { it > 0f && it < 1f } && rows.zipWithNext().all { (a, b) -> a < b }) { "Row lines must increase within 0..1" }
        require(areas.all { it.col1 <= columns.size + 1 && it.row1 <= rows.size + 1 }) { "A cell reaches past the layout's lines" }
    }

    /** Every vertical line from the left edge (0) to the right edge (1). */
    val xs: List<Float> get() = listOf(0f) + columns + 1f

    /** Every horizontal line from the top edge (0) to the bottom edge (1). */
    val ys: List<Float> get() = listOf(0f) + rows + 1f
}

/**
 * A collage layer (v17): photos in a layout, with even [gap]s between cells, a [margin] around
 * them, rounded cells and a [background] behind. Each cell is an ordinary photo; its frame (size and
 * place) always comes from the layout, so only its picture, crop and effects are its own.
 */
@Serializable
@SerialName("collage")
data class CollageNode(
    override val id: String,
    override val name: String = "Collage",
    override val locked: Boolean = false,
    override val hidden: Boolean = false,
    override val size: Size,
    override val transform: Transform,
    override val opacity: Animatable<Float> = Animatable(1f),
    override val constraints: Constraints = Constraints(),
    override val blend: BlendMode = BlendMode.NORMAL,
    val layout: CollageLayout,
    val gap: Float = 12f,
    val margin: Float = 0f,
    val cornerRadius: Float = 0f,
    val background: Fill? = null,
    /** One photo per layout cell, in the layout's order. */
    val cells: List<ImageNode>,
    /** v18: the collage style last applied (its id), so the Style panel shows that style's own settings. */
    val style: String? = null,
    /** v18: cells lean up to this many degrees each way (a scattered-prints look); 0 keeps them straight. */
    val tilt: Float = 0f,
    /** v18: a border on every cell that has none of its own. */
    val cellBorder: Border? = null,
    /** v18: a shadow under every cell that has none of its own. */
    val cellShadow: Shadow? = null,
    /** v19: how the layer animates in, out and while shown; null = it doesn't. */
    override val animation: LayerAnimation? = null,
) : Node {
    init {
        require(cells.size == layout.areas.size) { "A collage needs one photo per cell (${layout.areas.size}), has ${cells.size}" }
        require(gap >= 0f && margin >= 0f && cornerRadius >= 0f) { "Gap, margin and corners cannot be negative" }
        require(tilt.isFinite()) { "Tilt must be a number" }
    }

    /** Cell [index]'s lean in degrees: fixed per cell (so it doesn't jump around), between -[tilt] and [tilt]. */
    fun cellTilt(index: Int): Float {
        if (tilt == 0f) return 0f
        // A steady pseudo-random value per cell: alternating sides, varied amounts.
        val wobble = listOf(-0.8f, 0.55f, -0.35f, 0.9f, -0.6f, 0.3f, -0.95f, 0.7f, -0.45f)[index % 9]
        return tilt * wobble
    }

    /** Cell [index]'s frame in the collage's own space (0,0 = its top left). */
    fun cellFrame(index: Int): Rect {
        val a = layout.areas[index]
        val xs = layout.xs
        val ys = layout.ys
        val innerW = (size.width - 2 * margin).coerceAtLeast(0f)
        val innerH = (size.height - 2 * margin).coerceAtLeast(0f)
        val half = gap / 2f
        val left = margin + xs[a.col0] * innerW + if (a.col0 > 0) half else 0f
        val right = margin + xs[a.col1] * innerW - if (a.col1 < xs.lastIndex) half else 0f
        val top = margin + ys[a.row0] * innerH + if (a.row0 > 0) half else 0f
        val bottom = margin + ys[a.row1] * innerH - if (a.row1 < ys.lastIndex) half else 0f
        return Rect(left, top, maxOf(right, left + MIN_CELL_PX), maxOf(bottom, top + MIN_CELL_PX))
    }

    /**
     * The cells as photos placed in their frames (in the collage's own space): what selection, hit
     * testing and editing see, so a cell's size and place always come from the layout.
     */
    fun laidOutCells(): List<ImageNode> = cells.mapIndexed { i, photo ->
        val r = cellFrame(i)
        val size = Size(r.width, r.height)
        val position = Vec2(r.left + r.width / 2f, r.top + r.height / 2f)
        val transform = Transform(position = Animatable(position), rotation = Animatable(cellTilt(i)))
        if (photo.size == size && photo.transform == transform) photo
        else photo.copy(size = size, transform = transform)
    }

    /**
     * Cell [index] as drawn: laid out, with the collage's corners, cell border and cell shadow
     * unless the cell has its own.
     */
    fun cellForDrawing(index: Int): ImageNode {
        val photo = laidOutCells()[index]
        return photo.copy(
            cornerRadius = if (photo.cornerRadius > 0f || cornerRadius <= 0f) photo.cornerRadius else cornerRadius,
            border = photo.border ?: cellBorder,
            shadow = photo.shadow ?: cellShadow,
        )
    }

    /** The same collage with each cell's stored frame matching the layout. */
    fun withCellFrames(): CollageNode {
        val laid = laidOutCells()
        return if (laid == cells) this else copy(cells = laid)
    }

    companion object {
        /** A cell never shrinks below this, so it stays visible and touchable. */
        const val MIN_CELL_PX = 1f
    }
}
