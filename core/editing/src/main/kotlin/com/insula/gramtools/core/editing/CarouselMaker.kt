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
            if (group.size < 2) {
                fullPhoto(group.first(), left, 0f, w, h)
            } else {
                // The layout that suits these photos best, each photo in the cell that fits its shape.
                SmartCollage.create(newId(), Vec2(left + w / 2f, h / 2f), Size(w - 2 * inset, h - 2 * inset), group, gap = w * 0.012f)
                    .apply(p.copy(layers = emptyList())).layers.single()
            }
        }
        return p.copy(layers = layers, assets = photos.take(per * NewProjects.MAX_SLIDES).associateBy { it.id })
    }

    /** Each photo shows for this long in a Reel made from photos (when the song is long enough). */
    const val REEL_PHOTO_MS = 2_500L

    /** Shortest and longest a photo shows in a Reel paced to a song (a slow zoom keeps a long one moving). */
    const val REEL_MIN_PHOTO_MS = 1_500L
    const val REEL_MAX_PHOTO_MS = 8_000L

    /** How long each of [photos] photos shows so they fill a [partMs]-long part of a song. */
    fun reelPhotoMs(partMs: Long, photos: Int): Long = (partMs / photos.coerceAtLeast(1)).coerceIn(REEL_MIN_PHOTO_MS, REEL_MAX_PHOTO_MS)

    /**
     * A Reel from [photos] and an optional [song]: each photo fills the screen in turn with a slow
     * zoom, fading in over the one before. With a song, the photos share the first part of it
     * (each 1.5–4 s), and the music fades out at the end.
     */
    fun photosToReel(
        photos: List<Asset>,
        song: Asset?,
        nowMs: Long,
        name: String = "Photo Reel",
        /** The part of the song that plays (null = from its start); the photos are paced to it. */
        part: com.insula.gramtools.core.model.SongPart? = null,
    ): Project {
        val base = com.insula.gramtools.core.model.NewProjects.format(com.insula.gramtools.core.model.CanvasFormat.REEL, nowMs).copy(name = name)
        val w = base.slideSize.width.toFloat()
        val h = base.slideSize.height.toFloat()
        val n = photos.size.coerceAtLeast(1)
        val songPart = song?.takeIf { it.durationMs > 0L }?.let { s -> (part ?: com.insula.gramtools.core.model.SongPart(0L, s.durationMs)).within(s.durationMs) }
        val each = if (songPart != null) reelPhotoMs(songPart.lengthMs, n) else REEL_PHOTO_MS
        val fade = 400L
        val length = (each * n).coerceAtMost(AnimationEdits.MAX_LENGTH_MS)
        val layers = photos.mapIndexed { i, a ->
            val start = i * each
            val last = i == photos.lastIndex
            fullPhoto(a, 0f, 0f, w, h).copy(
                animation = com.insula.gramtools.core.model.LayerAnimation(
                    enter = if (i == 0) null else com.insula.gramtools.core.model.Motion("fade", durationMs = fade),
                    loop = com.insula.gramtools.core.model.Motion("ken-burns", durationMs = each * 2 + fade * 2, strength = 0.8f),
                    startMs = start,
                    // Each photo stays until the next has faded in over it.
                    endMs = if (last) null else (start + each + fade).coerceAtMost(length),
                ),
            )
        }.filter { (it.animation?.startMs ?: 0L) < length }
        val track = song?.let {
            val from = songPart?.fromMs ?: 0L
            val end = minOf(from + length, songPart?.toMs ?: it.durationMs)
            com.insula.gramtools.core.model.AudioTrack(
                newId(), it.id, trimStartMs = from, trimEndMs = end.takeIf { e -> e < it.durationMs }, fadeOutMs = minOf(1_500L, length / 4),
            )
        }
        return base.copy(
            layers = layers,
            assets = (photos + listOfNotNull(song)).associateBy { it.id },
            audio = listOfNotNull(track),
            timeline = base.timeline.copy(durationMs = length),
        )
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
