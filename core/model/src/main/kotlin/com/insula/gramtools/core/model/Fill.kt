package com.insula.gramtools.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** How an area is painted: a background or a shape. */
@Serializable
sealed interface Fill {
    @Serializable
    @SerialName("solid")
    data class Solid(
        val color: Color,
        /** v9: the brand color role this color stands for, if any. */
        val role: ColorRole? = null,
    ) : Fill

    /** [angleDegrees]: 0 runs left to right, 90 runs top to bottom. */
    @Serializable
    @SerialName("linear")
    data class LinearGradient(
        val stops: List<GradientStop>,
        val angleDegrees: Float = 0f,
        /** v5: mirror the gradient from the middle out (a "reflected" gradient). */
        val reflect: Boolean = false,
        /**
         * v7: where the gradient starts and ends, as fractions of the area (may lie outside 0..1, so
         * a transition can run past the object's edges). Null: span the area along [angleDegrees].
         */
        val start: Vec2? = null,
        val end: Vec2? = null,
    ) : Fill {
        init { requireValidStops(stops) }
    }

    /** [center] is a 0..1 fraction of the area; [radius] is a fraction of its larger side. */
    @Serializable
    @SerialName("radial")
    data class RadialGradient(
        val stops: List<GradientStop>,
        val center: Vec2 = Vec2.Center,
        val radius: Float = 0.5f,
    ) : Fill {
        init {
            requireValidStops(stops)
            require(radius > 0f) { "Radial gradient radius must be positive" }
        }
    }

    /** Used from Phase 2 for image and blurred-image backgrounds. */
    /** v5: an angular (conic) gradient sweeping around [center], starting at [angleDegrees]. */
    @Serializable
    @SerialName("sweep")
    data class SweepGradient(
        val stops: List<GradientStop>,
        val center: Vec2 = Vec2.Center,
        val angleDegrees: Float = 0f,
    ) : Fill {
        init { requireValidStops(stops) }
    }

    @Serializable
    @SerialName("image")
    data class ImageFill(
        val assetId: String,
        val fit: ImageFit = ImageFit.COVER,
        val blurRadius: Float = 0f,
    ) : Fill
}

@Serializable
data class GradientStop(
    val offset: Float,
    val color: Color,
    /** v9: the brand color role this stop stands for, if any. */
    val role: ColorRole? = null,
) {
    init {
        require(offset in 0f..1f) { "Gradient stop offset must be within 0..1, was $offset" }
    }
}

@Serializable
enum class ImageFit { COVER, CONTAIN, STRETCH }

private fun requireValidStops(stops: List<GradientStop>) {
    require(stops.size >= 2) { "A gradient needs at least 2 stops" }
    require(stops.zipWithNext().all { (a, b) -> a.offset <= b.offset }) {
        "Gradient stops must be sorted by offset"
    }
}
