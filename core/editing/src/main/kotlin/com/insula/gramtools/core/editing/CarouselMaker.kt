package com.insula.gramtools.core.editing

import com.insula.gramtools.core.model.Animatable
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.CarouselAspect
import com.insula.gramtools.core.model.ColorRole
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.NewProjects
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.Transform
import com.insula.gramtools.core.model.Vec2
import com.insula.gramtools.core.model.newId

/** One-tap carousels made from photos: a photo dump and a seamless panorama. Both are ordinary, editable designs. */
object CarouselMaker {
    /** Panoramas span 2 to this many slides. */
    const val MAX_PANORAMA_SLIDES = 10

    private fun base(aspect: CarouselAspect, slides: Int, nowMs: Long, name: String, brand: Brand?): Project {
        val p = NewProjects.carousel(aspect, slides.coerceIn(NewProjects.MIN_SLIDES, NewProjects.MAX_SLIDES), nowMs, name)
        if (brand == null) return p
        val bg = brand.colors[ColorRole.BACKGROUND] ?: return p.copy(palette = brand.colors)
        return p.copy(background = Fill.Solid(bg, role = ColorRole.BACKGROUND), palette = brand.colors)
    }

    /** A photo filling [frame] (artboard rect left/top/width/height), cropped to cover it. */
    private fun fullPhoto(asset: Asset, left: Float, top: Float, w: Float, h: Float) = ImageNode(
        id = newId(), name = "Photo", assetId = asset.id, size = Size(w, h),
        transform = Transform(position = Animatable(Vec2(left + w / 2f, top + h / 2f))),
        crop = CropMath.cover(asset.width, asset.height, w, h),
    )

    /**
     * A photo dump: [photos] in order, [perSlide] to a slide. One per slide fills each slide;
     * more makes a collage per slide (the last slide's layout fits however many are left). At least
     * two slides; at most 20 (extra photos are left out).
     */
    fun photoDump(photos: List<Asset>, aspect: CarouselAspect, perSlide: Int, nowMs: Long, brand: Brand? = null, name: String = "Photo dump"): Project {
        val per = perSlide.coerceIn(1, 9)
        val groups = photos.chunked(per).take(NewProjects.MAX_SLIDES)
        val p = base(aspect, maxOf(groups.size, NewProjects.MIN_SLIDES), nowMs, name, brand)
        val w = p.slideSize.width.toFloat()
        val h = p.slideSize.height.toFloat()
        val inset = minOf(w, h) * 0.04f
        val layers = groups.mapIndexed { slide, group ->
            val left = slide * w
            val layout = if (group.size >= 2) CollageLayouts.forPhotos(group.size).firstOrNull()?.layout else null
            if (layout == null) {
                fullPhoto(group.first(), left, 0f, w, h)
            } else {
                val made = CollageEdits.create(newId(), Vec2(left + w / 2f, h / 2f), Size(w - 2 * inset, h - 2 * inset), layout, group, gap = w * 0.012f)
                    .apply(p.copy(layers = emptyList()))
                made.layers.single()
            }
        }
        return p.copy(layers = layers, assets = photos.take(per * NewProjects.MAX_SLIDES).associateBy { it.id })
    }

    /** A seamless panorama: one photo across [slides] slides, so swiping reveals it piece by piece. */
    fun panorama(photo: Asset, aspect: CarouselAspect, slides: Int, nowMs: Long, brand: Brand? = null, name: String = "Panorama"): Project {
        val n = slides.coerceIn(2, MAX_PANORAMA_SLIDES)
        val p = base(aspect, n, nowMs, name, brand)
        val w = p.artboardWidth.toFloat()
        val h = p.artboardHeight.toFloat()
        return p.copy(layers = listOf(fullPhoto(photo, 0f, 0f, w, h).copy(name = "Panorama")), assets = mapOf(photo.id to photo))
    }

    /** How many slides suit a panorama of [photo] at [aspect]: its width shown at full slide height, 2 to 10. */
    fun suggestedPanoramaSlides(photo: Asset, aspect: CarouselAspect): Int {
        if (photo.width <= 0 || photo.height <= 0) return 3
        val slideAspect = aspect.size.width.toFloat() / aspect.size.height
        val photoAspect = photo.width.toFloat() / photo.height
        return (photoAspect / slideAspect).toInt().coerceIn(2, MAX_PANORAMA_SLIDES)
    }
}
