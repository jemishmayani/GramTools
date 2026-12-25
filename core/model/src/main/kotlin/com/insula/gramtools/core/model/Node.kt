package com.insula.gramtools.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A layer on the artboard. Positions are in artboard pixels and may cross slide boundaries.
 *
 * Groups, shapes and (from schema v2) images. Text and video layers are added in later phases.
 */
@Serializable
sealed interface Node {
    val id: String
    val name: String
    val locked: Boolean
    val hidden: Boolean
    val size: Size
    val transform: Transform
    val opacity: Animatable<Float>
    /** v21: how the layer keeps its place when the design is resized; null = placed automatically. */
    val pin: Pin?
    /** How this layer mixes with what's beneath it (v6). */
    val blend: BlendMode
    /** v19: entrance, exit and loop animation, and when the layer is on screen. */
    val animation: LayerAnimation?
}

/** Layer blend modes, as in photo editors. */
@Serializable
enum class BlendMode {
    NORMAL, MULTIPLY, SCREEN, OVERLAY, DARKEN, LIGHTEN, COLOR_DODGE, COLOR_BURN,
    HARD_LIGHT, SOFT_LIGHT, DIFFERENCE, EXCLUSION, HUE, SATURATION, COLOR, LUMINOSITY,
}

/**
 * Position, scale and rotation of a node.
 * [position] is where the node's [pivot] sits on the artboard; [pivot] is a 0..1 fraction of the node's size.
 */
@Serializable
data class Transform(
    val position: Animatable<Vec2>,
    val scale: Animatable<Vec2> = Animatable(Vec2.One),
    val rotation: Animatable<Float> = Animatable(0f),
    val pivot: Vec2 = Vec2.Center,
)

/**
 * v21: where a layer holds on when its design is resized to another format. Layers without one
 * are placed automatically (by the side they're nearest, as a designer would).
 */
@Serializable
data class Pin(
    val horizontal: PinEdge = PinEdge.AUTO,
    val vertical: PinEdge = PinEdge.AUTO,
    /** Grows and shrinks with the slide; off keeps its size. */
    val scale: Boolean = true,
)

/** Where a layer holds on along one direction: START is the left or top, END the right or bottom. */
@Serializable
enum class PinEdge { AUTO, START, CENTER, END, STRETCH }

@Serializable
@SerialName("group")
data class GroupNode(
    override val id: String,
    override val name: String = "Group",
    override val locked: Boolean = false,
    override val hidden: Boolean = false,
    override val size: Size,
    override val transform: Transform,
    override val opacity: Animatable<Float> = Animatable(1f),
    override val pin: Pin? = null,
    override val blend: BlendMode = BlendMode.NORMAL,
    /** Bottom to top. */
    val children: List<Node> = emptyList(),
    /** v19: how the layer animates in, out and while shown; null = it doesn't. */
    override val animation: LayerAnimation? = null,
) : Node

@Serializable
@SerialName("shape")
data class ShapeNode(
    override val id: String,
    override val name: String = "Shape",
    override val locked: Boolean = false,
    override val hidden: Boolean = false,
    override val size: Size,
    override val transform: Transform,
    override val opacity: Animatable<Float> = Animatable(1f),
    override val pin: Pin? = null,
    override val blend: BlendMode = BlendMode.NORMAL,
    val shape: ShapeType = ShapeType.RECT,
    val fill: Fill,
    val cornerRadius: Float = 0f,
    val border: Border? = null,
    val shadow: Shadow? = null,
    /** v14: for [ShapeType.ARROW], how the arrow looks. The arrow runs left to right across the box. */
    val arrow: ArrowStyle? = null,
    /** v18: the Look last applied (its id), so the Looks panel shows that look's own settings. */
    val look: String? = null,
    /** v19: how the layer animates in, out and while shown; null = it doesn't. */
    override val animation: LayerAnimation? = null,
) : Node

@Serializable
enum class ShapeType { RECT, ELLIPSE, ARROW }

/** The shape at an arrow end. Each points along the line, its tip at the end of the path. */
@Serializable
enum class ArrowHead { NONE, TRIANGLE, STEALTH, OPEN, CIRCLE, SQUARE, DIAMOND, BAR, STAR, HEART }

/** How a line is drawn. */
@Serializable
enum class LineStyle { SOLID, DASHED, DOTTED }

/** v15: one arrow end, styled like a small shape of its own. */
@Serializable
data class HeadStyle(
    val shape: ArrowHead = ArrowHead.TRIANGLE,
    /** Length as a multiple of the line thickness. */
    val size: Float = 3.5f,
    /** Proportion: below 1 narrower, above 1 wider. */
    val width: Float = 1f,
    /** Own color or gradient; null = same as the line. */
    val fill: Fill? = null,
    /** Outline only, instead of filled. */
    val hollow: Boolean = false,
    /** Extra turn in degrees, on top of following the line. */
    val angle: Float = 0f,
)

/** v14: an arrow's heads, path and line. Sizes are in artboard pixels unless noted. */
@Serializable
data class ArrowStyle(
    /** v15: the heads are shapes with their own size, proportion, color, outline and turn. */
    val start: HeadStyle = HeadStyle(ArrowHead.NONE),
    val end: HeadStyle = HeadStyle(ArrowHead.TRIANGLE),
    /** -1..1: how far a straight arrow bends (0 = straight), up or down. */
    val curve: Float = 0f,
    val thickness: Float = 10f,
    val line: LineStyle = LineStyle.SOLID,
    val roundEnds: Boolean = true,
    /** v15: follow [points] (a drawn path) instead of the straight or bent line. */
    val custom: Boolean = false,
    /** v15: the drawn path, as 0..1 fractions of the box, start to end. */
    val points: List<Vec2> = emptyList(),
    /** v15: 0 = sharp corners at every point, 1 = smooth flowing curves. */
    val smoothness: Float = 0.6f,
    /** v15: dash length and gap for dashed/dotted lines, as multiples of the thickness. */
    val dash: Float = 3f,
    val gap: Float = 2f,
) {
    val usesPath: Boolean get() = custom && points.size >= 2
}

/** A photo layer. The stored photo is never changed; crop, flip, mask and effects apply when drawing. */
@Serializable
@SerialName("image")
data class ImageNode(
    override val id: String,
    override val name: String = "Image",
    override val locked: Boolean = false,
    override val hidden: Boolean = false,
    override val size: Size,
    override val transform: Transform,
    override val opacity: Animatable<Float> = Animatable(1f),
    override val pin: Pin? = null,
    override val blend: BlendMode = BlendMode.NORMAL,
    val assetId: String,
    val crop: ImageCrop = ImageCrop.Full,
    val flipX: Boolean = false,
    val flipY: Boolean = false,
    val mask: MaskShape = MaskShape.RECT,
    /** Rounds the corners of the RECT mask. */
    val cornerRadius: Float = 0f,
    val adjust: Adjustments = Adjustments(),
    val border: Border? = null,
    val shadow: Shadow? = null,
    /** v5: blur as its own effect (replaces Adjustments.blur, which v5 files leave at 0). */
    val blur: BlurEffect? = null,
    /** v5: POLYGON sides or STAR points. */
    val maskSides: Int = 5,
    /** v5: STAR inner depth, 0.1..0.95 of the outer radius. */
    val maskInner: Float = 0.45f,
    /** v5: resizing from any handle keeps the layer's proportions. */
    val aspectLocked: Boolean = false,
    /** v9: a template spot showing "Add photo" until a photo is chosen. */
    val placeholder: Boolean = false,
    /** v13: draw the mask shape at 1:1 (largest square in the frame, centered); frame and crop are untouched. */
    val maskSquare: Boolean = false,
    /** v18: the Look last applied (its id), so the Looks panel shows that look's own settings. */
    val look: String? = null,
    /** v19: how the layer animates in, out and while shown; null = it doesn't. */
    override val animation: LayerAnimation? = null,
    /**
     * v20: a video layer: [assetId] is a video clip and this says what of it plays. Every photo tool
     * (crop, mask, Looks, Adjust, border, shadow, animation) works the same. A placeholder with a clip
     * is a video spot.
     */
    val video: VideoClip? = null,
    /** v23: how this photo or clip comes in over the one before it (see [Transitions]); null = a plain cut. */
    val transition: Transition? = null,
    /** v23: with its background removed, the photo it was made from (an asset id), so it can be put back. */
    val cutFrom: String? = null,
    /** v25: a ready-made color style, under [adjust]; null = none. */
    val filter: PhotoFilter? = null,
) : Node {
    val isVideo: Boolean get() = video != null
    /** In a shape (not a plain rectangle): resizing the frame then shows more or less photo instead of stretching it. */
    val inShape: Boolean get() = mask != MaskShape.RECT || maskSquare
}
