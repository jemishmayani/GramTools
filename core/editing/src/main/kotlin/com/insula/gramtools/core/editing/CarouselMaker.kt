package com.insula.gramtools.core.editing

import com.insula.gramtools.core.model.Animatable
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.AssetType
import com.insula.gramtools.core.model.CarouselAspect
import com.insula.gramtools.core.model.ColorRole
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.NewProjects
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.Transform
import com.insula.gramtools.core.model.Vec2
import com.insula.gramtools.core.model.VideoClip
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

    private val Asset.isVideo: Boolean get() = type == AssetType.VIDEO

    /** A photo, or a video playing once, filling the rectangle at [left], [top] (artboard pixels), cropped to cover it. */
    private fun fullPhoto(asset: Asset, left: Float, top: Float, w: Float, h: Float) = ImageNode(
        id = newId(), name = if (asset.isVideo) "Video" else "Photo", assetId = asset.id, video = if (asset.isVideo) VideoClip() else null, size = Size(w, h),
        transform = Transform(position = Animatable(Vec2(left + w / 2f, top + h / 2f))),
        crop = CropMath.cover(asset.width, asset.height, w, h),
    )

    /** [design] with [photo] filling its first slide, on top. */
    fun onePhoto(design: Project, photo: Asset): Project {
        val r = design.slideRect(0)
        return design.copy(layers = design.layers + fullPhoto(photo, r.left, r.top, r.width, r.height), assets = design.assets + (photo.id to photo))
    }

    /**
     * A photo dump: [photos] in order, [perSlide] to a slide. One per slide fills each slide;
     * more makes a collage per slide (the last slide's layout fits however many are left). At least
     * two slides; at most 20 (extra photos are left out). Videos among them play: a slide's own video
     * once, ones in a collage over and over. The design is as long as its longest video.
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
                    .apply(p.copy(layers = emptyList(), assets = group.associateBy { it.id })).layers.single()
            }
        }
        val made = p.copy(layers = layers, assets = photos.take(per * NewProjects.MAX_SLIDES).associateBy { it.id })
        return with(VideoEdits) { made.longEnoughForClips() }
    }

    /** Each photo shows for this long in a Reel made from photos (when the song is long enough). */
    const val REEL_PHOTO_MS = 2_500L

    /** Shortest and longest a photo shows in a Reel paced to a song (a slow zoom keeps a long one moving). */
    const val REEL_MIN_PHOTO_MS = 1_500L
    const val REEL_MAX_PHOTO_MS = 8_000L

    /** How long each of [photos] photos shows so they fill a [partMs]-long part of a song. */
    fun reelPhotoMs(partMs: Long, photos: Int): Long = (partMs / photos.coerceAtLeast(1)).coerceIn(REEL_MIN_PHOTO_MS, REEL_MAX_PHOTO_MS)

    /** A video in a Reel without a song plays this much of itself at most. */
    const val REEL_VIDEO_MS = 10_000L

    /**
     * How long each of [items] is on screen in a Reel. Without a song ([partMs] null) a photo gets
     * [REEL_PHOTO_MS] and a video its own length, up to [REEL_VIDEO_MS]. With one, everything shares
     * the part of it that plays, and a video shorter than its share gives what it doesn't need to the
     * others.
     */
    fun reelTimes(items: List<Asset>, partMs: Long?): List<Long> {
        fun own(a: Asset) = a.durationMs.coerceIn(REEL_MIN_VIDEO_MS, REEL_VIDEO_MS)
        if (partMs == null) return items.map { if (it.isVideo) own(it) else REEL_PHOTO_MS }
        val short = HashSet<Int>()
        var each = reelPhotoMs(partMs, items.size)
        while (true) {
            val more = items.indices.filter { it !in short && items[it].isVideo && own(items[it]) < each }
            if (more.isEmpty()) break
            short += more
            if (short.size == items.size) break
            each = reelPhotoMs(partMs - short.sumOf { own(items[it]) }, items.size - short.size)
        }
        return items.indices.map { if (it in short) own(items[it]) else each }
    }

    private const val REEL_MIN_VIDEO_MS = 500L

    /**
     * A Reel from [photos] (videos too) and an optional [song]: each fills the screen in turn, a photo
     * with a slow zoom, fading in over the one before ([reelTimes] says how long each shows). With a
     * song, they share the part of it that plays, the videos' own sound is off, and the music fades
     * out at the end; without one, the videos' sound fades from one to the next.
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
        val songPart = song?.takeIf { it.durationMs > 0L }?.let { s -> (part ?: com.insula.gramtools.core.model.SongPart(0L, s.durationMs)).within(s.durationMs) }
        val times = reelTimes(photos, songPart?.lengthMs)
        val starts = times.runningFold(0L) { at, ms -> at + ms }
        val fade = 400L
        val length = starts.last().coerceIn(AnimationEdits.MIN_LENGTH_MS, AnimationEdits.MAX_LENGTH_MS)
        val layers = photos.mapIndexed { i, a ->
            val start = starts[i]
            val each = times[i]
            val last = i == photos.lastIndex
            val node = fullPhoto(a, 0f, 0f, w, h)
            node.copy(
                // Only the part that shows, so its sound stops (and fades) with it.
                video = node.video?.copy(
                    trimEndMs = (each + if (last) 0L else fade).takeIf { it < a.durationMs },
                    muted = song != null, fadeInMs = if (i == 0) 0L else fade, fadeOutMs = fade,
                ),
                animation = com.insula.gramtools.core.model.LayerAnimation(
                    enter = if (i == 0) null else com.insula.gramtools.core.model.Motion("fade", durationMs = fade),
                    loop = if (a.isVideo) null else com.insula.gramtools.core.model.Motion("ken-burns", durationMs = each * 2 + fade * 2, strength = 0.8f),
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
