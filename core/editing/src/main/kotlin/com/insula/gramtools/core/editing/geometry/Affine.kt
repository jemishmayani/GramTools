package com.insula.gramtools.core.editing.geometry

import com.insula.gramtools.core.model.Vec2
import kotlin.math.cos
import kotlin.math.sin

/**
 * A 2D affine transform, computed in Double for precision:
 * x' = a·x + c·y + tx, y' = b·x + d·y + ty.
 */
data class Affine(
    val a: Double = 1.0,
    val b: Double = 0.0,
    val c: Double = 0.0,
    val d: Double = 1.0,
    val tx: Double = 0.0,
    val ty: Double = 0.0,
) {
    /** Returns this · other: [other] is applied first, then this. */
    operator fun times(o: Affine) = Affine(
        a = a * o.a + c * o.b,
        b = b * o.a + d * o.b,
        c = a * o.c + c * o.d,
        d = b * o.c + d * o.d,
        tx = a * o.tx + c * o.ty + tx,
        ty = b * o.tx + d * o.ty + ty,
    )

    fun map(p: Vec2): Vec2 = Vec2(
        (a * p.x + c * p.y + tx).toFloat(),
        (b * p.x + d * p.y + ty).toFloat(),
    )

    /** Maps a direction (ignores translation). */
    fun mapVector(v: Vec2): Vec2 = Vec2((a * v.x + c * v.y).toFloat(), (b * v.x + d * v.y).toFloat())

    val determinant: Double get() = a * d - b * c

    /** Null when the transform collapses space (zero scale) and cannot be inverted. */
    fun invert(): Affine? {
        val det = determinant
        if (kotlin.math.abs(det) < 1e-12) return null
        val ia = d / det
        val ib = -b / det
        val ic = -c / det
        val id = a / det
        return Affine(ia, ib, ic, id, -(ia * tx + ic * ty), -(ib * tx + id * ty))
    }

    companion object {
        val Identity = Affine()

        fun translate(x: Double, y: Double) = Affine(tx = x, ty = y)

        fun scale(sx: Double, sy: Double) = Affine(a = sx, d = sy)

        fun rotateDegrees(degrees: Double): Affine {
            val r = Math.toRadians(degrees)
            val cs = cos(r)
            val sn = sin(r)
            return Affine(a = cs, b = sn, c = -sn, d = cs)
        }
    }
}
