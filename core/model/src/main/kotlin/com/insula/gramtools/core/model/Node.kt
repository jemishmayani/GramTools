package com.insula.gramtools.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A layer on the artboard. Positions are in artboard pixels and may cross slide boundaries.
 *
 * Phase 0 defines [GroupNode] and [ShapeNode]. Image, text and video nodes are added in later phases.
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
    val constraints: Constraints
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

/** Layout intent used by format adaptation (Phase 8). */
@Serializable
data class Constraints(
    val horizontal: Constraint = Constraint.CENTER,
    val vertical: Constraint = Constraint.CENTER,
)

@Serializable
enum class Constraint { START, CENTER, END, STRETCH, SCALE }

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
    override val constraints: Constraints = Constraints(),
    /** Bottom to top. */
    val children: List<Node> = emptyList(),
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
    override val constraints: Constraints = Constraints(),
    val shape: ShapeType = ShapeType.RECT,
    val fill: Fill,
    val cornerRadius: Float = 0f,
) : Node

@Serializable
enum class ShapeType { RECT, ELLIPSE }
