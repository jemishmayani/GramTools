package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.centerX
import com.insula.gramtools.core.editing.geometry.centerY
import com.insula.gramtools.core.editing.geometry.collageOf
import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.editing.geometry.updateNode
import com.insula.gramtools.core.editing.geometry.updateSiblingsOf
import com.insula.gramtools.core.model.Animatable
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.LayerAnimation
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.Rect
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.Transform
import com.insula.gramtools.core.model.Vec2
import com.insula.gramtools.core.model.VideoClip

/**
 * Video clips: a video layer is a photo layer with a [VideoClip], so every photo tool applies.
 * Each command is one undo step; a clip longer than the design stretches it (up to the maximum).
 */
object VideoEdits {
    /** The design made long enough for every clip to play through once (a still design gets a length). */
    fun Project.longEnoughForClips(): Project {
        var needed = 0L
        fun visit(n: com.insula.gramtools.core.model.Node) {
            when (n) {
                is ImageNode -> n.video?.let { c ->
                    val a = assets[n.assetId] ?: return@let
                    needed = maxOf(needed, (n.animation?.startMs ?: 0L) + c.playMs(a.durationMs.coerceAtLeast(1L)))
                }
                is com.insula.gramtools.core.model.GroupNode -> n.children.forEach(::visit)
                is com.insula.gramtools.core.model.CollageNode -> n.cells.forEach(::visit)
                else -> Unit
            }
        }
        layers.forEach(::visit)
        val len = needed.coerceAtMost(AnimationEdits.MAX_LENGTH_MS)
        return if (len <= timeline.durationMs) this else copy(timeline = timeline.copy(durationMs = len))
    }

    /** A new video layer [id] of [asset] covering [area] (usually the slide), on top. */
    fun add(asset: Asset, area: Rect, id: String) = Command { p ->
        val node = ImageNode(
            id = id, name = "Video", size = Size(area.width, area.height),
            transform = Transform(position = Animatable(Vec2(area.centerX, area.centerY))),
            assetId = asset.id,
            crop = CropMath.cover(asset.width, asset.height, area.width, area.height),
            video = VideoClip(),
        )
        p.copy(layers = p.layers + node, assets = p.assets + (asset.id to asset)).longEnoughForClips()
    }

    /** Puts [asset] into photo or video spot [spotId] (or replaces a layer's clip), keeping its frame, look and animation. */
    fun fill(spotId: String, asset: Asset) = Command { p ->
        // In a collage cell the clip loops, and only one clip of the collage plays its sound.
        val collage = p.collageOf(spotId)
        val filled = p.copy(assets = p.assets + (asset.id to asset)).updateNode(spotId) { n ->
            val img = n as? ImageNode ?: return@updateNode n
            img.copy(
                assetId = asset.id, placeholder = false, cutFrom = null,
                crop = CropMath.cover(asset.width, asset.height, img.size.width, img.size.height),
                video = (img.video ?: VideoClip(loop = collage != null)).let { it.copy(trimStartMs = 0, trimEndMs = null) },
            )
        }
        if (collage != null) with(CollageEdits) { filled.oneSound(collage.id) } else filled.longEnoughForClips()
    }

    /** Changes the clip settings of video layers [ids] (trim, speed, sound, loop). */
    fun change(ids: Collection<String>, change: (VideoClip) -> VideoClip) = Command { p ->
        ids.fold(p) { acc, id ->
            acc.updateNode(id) { n -> (n as? ImageNode)?.video?.let { n.copy(video = change(it)) } ?: n }
        }.longEnoughForClips()
    }

    /** Turns the sound of video layers [ids] off or on; their volume is kept (one turned all the way down comes back at full). */
    fun setMuted(ids: Collection<String>, muted: Boolean) = change(ids) {
        it.copy(muted = muted, volume = if (!muted && it.volume <= 0f) 1f else it.volume)
    }

    /**
     * Cuts video layer [id] at design moment [atMs] into two layers on the same clip: the first ends
     * there, the second ([newId], just above) starts there from the same clip moment. Looping clips
     * and moments outside the layer's time aren't split.
     */
    fun split(id: String, atMs: Long, newId: String) = Command { p ->
        val n = p.findNode(id) as? ImageNode ?: return@Command p
        val clip = n.video ?: return@Command p
        if (clip.loop) return@Command p
        val asset = p.assets[n.assetId] ?: return@Command p
        val a = n.animation ?: LayerAnimation()
        val start = a.startMs
        val end = a.endMs ?: p.timeline.durationMs
        if (atMs <= start + MIN_PART_MS || atMs >= end - MIN_PART_MS) return@Command p
        val cut = clip.sourceAt(atMs - start, asset.durationMs.coerceAtLeast(1L))
        if (cut <= clip.trimStartMs || cut >= (clip.trimEndMs ?: asset.durationMs)) return@Command p
        // The sound carries on across the cut: only the first part fades in, only the second fades out.
        val first = n.copy(video = clip.copy(trimEndMs = cut, fadeOutMs = 0), animation = a.copy(endMs = atMs, exit = null))
        val second = n.copy(
            id = newId, video = clip.copy(trimStartMs = cut, fadeInMs = 0), transition = null,
            animation = a.cutAt(atMs).takeUnless { it.isEmpty },
        )
        p.updateSiblingsOf(id) { siblings ->
            val i = siblings.indexOfFirst { it.id == id }
            siblings.toMutableList().also { it[i] = first; it.add(i + 1, second) }
        }
    }

    /**
     * Drags the start of video layer [base] (as it was when the drag began) to design moment
     * [startMs]: the layer starts later or earlier and its clip skips ahead or back by the same
     * amount, so every picture stays at its moment. It can't go back past the clip's first frame,
     * or leave less than [MIN_PART_MS] of clip or of time on screen.
     */
    fun trimHead(base: ImageNode, startMs: Long) = Command { p ->
        val clip = base.video ?: return@Command p
        val clipMs = p.assets[base.assetId]?.durationMs?.coerceAtLeast(1L) ?: return@Command p
        val a = base.animation ?: LayerAnimation()
        val end = a.endMs ?: p.timeline.durationMs
        val clipEnd = (clip.trimEndMs ?: clipMs).coerceAtMost(clipMs)
        val earliest = maxOf(0L, a.startMs - (clip.trimStartMs / clip.speed).toLong())
        val latest = minOf(end - MIN_PART_MS, a.startMs + ((clipEnd - clip.trimStartMs - MIN_PART_MS) / clip.speed).toLong())
        if (latest < earliest) return@Command p
        val s = startMs.coerceIn(earliest, latest)
        val trim = (clip.trimStartMs + (s - a.startMs) * clip.speed).toLong().coerceIn(0L, clipEnd - 1L)
        p.updateNode(base.id) { n ->
            val img = n as? ImageNode ?: return@updateNode n
            img.copy(
                video = img.video?.copy(trimStartMs = trim),
                animation = (img.animation ?: LayerAnimation()).copy(startMs = s).takeUnless { it.isEmpty },
            )
        }
    }

    /**
     * Drags the end of video layer [base] (as it was when the drag began) to design moment [endMs]:
     * the clip stops there. Past the clip's last frame the layer just stays on screen, holding it
     * (a looping clip keeps looping). Never shorter than [MIN_PART_MS] or past the design's end.
     */
    fun trimTail(base: ImageNode, endMs: Long) = Command { p ->
        val clip = base.video ?: return@Command p
        val clipMs = p.assets[base.assetId]?.durationMs?.coerceAtLeast(1L) ?: return@Command p
        val len = p.timeline.durationMs
        val a = base.animation ?: LayerAnimation()
        if (len < a.startMs + MIN_PART_MS) return@Command p
        val e = endMs.coerceIn(a.startMs + MIN_PART_MS, len)
        val trimEnd = if (clip.loop) {
            clip.trimEndMs
        } else {
            (clip.trimStartMs + ((e - a.startMs) * clip.speed).toLong()).takeIf { it < clipMs }
        }
        p.updateNode(base.id) { n ->
            val img = n as? ImageNode ?: return@updateNode n
            img.copy(
                video = img.video?.copy(trimEndMs = trimEnd),
                animation = (img.animation ?: LayerAnimation()).copy(endMs = e.takeIf { it < len }).takeUnless { it.isEmpty },
            )
        }
    }

    /**
     * This animation from design moment [atMs] on, for the second part of a layer cut there: no
     * entrance, and a repeating motion (a slow zoom) carries on from where the first part left it.
     */
    internal fun LayerAnimation.cutAt(atMs: Long): LayerAnimation = copy(
        startMs = atMs, enter = null,
        loopOffsetMs = loop?.let { (loopOffsetMs + atMs - startMs) % it.durationMs.coerceAtLeast(1L) } ?: 0L,
    )

    /** Each part of a split is at least this long. */
    const val MIN_PART_MS = 100L
}
