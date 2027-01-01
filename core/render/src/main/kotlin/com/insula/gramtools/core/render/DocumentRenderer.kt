package com.insula.gramtools.core.render

import android.graphics.Canvas
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.TextNode
import android.graphics.Typeface
import android.graphics.ColorMatrixColorFilter
import android.graphics.Path
import android.graphics.Rect
import com.insula.gramtools.core.model.Adjustments
import com.insula.gramtools.core.model.Border
import com.insula.gramtools.core.model.BorderPosition
import com.insula.gramtools.core.model.MaskShape
import com.insula.gramtools.core.model.Shadow
import com.insula.gramtools.core.model.ImageFit
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.GroupNode
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.Node
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ShapeNode
import com.insula.gramtools.core.model.ShapeType
import com.insula.gramtools.core.model.valueAt
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import com.insula.gramtools.core.model.Rect as ArtRect

enum class RenderQuality {
    /** On-screen editing. May use downsampled images (from Phase 2). */
    PREVIEW,

    /** Files the user exports. Always full resolution. */
    EXPORT,
}

/**
 * The single renderer used everywhere: editor preview, thumbnails, image export and,
 * from Phase 7, video frames. What the user sees is exactly what they export.
 *
 * It draws in artboard pixels with [region]'s top-left at the canvas origin; the caller
 * applies any zoom by scaling the canvas first. Editor overlays (selection, grids, guides)
 * are never drawn here.
 *
 * Not thread-safe (it reuses paint objects): use one instance per thread.
 */
class DocumentRenderer {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bounds = RectF()
    private val maskPath = Path()
    private val src = Rect()
    private var project: Project? = null
    private var pixelScale = 1f
    private var interactive = false

    /** Most recent effect for each base key (any resolution), reused while [interactive]. */
    private val latestEffect = java.util.concurrent.ConcurrentHashMap<String, Blur.Blurred>()

    /** One color filter per distinct filter and adjustment, so several such photos don't rebuild them every frame. */
    private val colorFilters = HashMap<Pair<com.insula.gramtools.core.model.PhotoFilter?, Adjustments>, ColorMatrixColorFilter>()

    /**
     * Cached effect for [key]. On a miss: while interactive, the latest version of [baseKey] at any
     * resolution is reused (no work during a gesture); otherwise it is computed and remembered.
     */
    /**
     * A cached effect. [slot] names the thing being drawn (one photo's blur, one text's shadow) and
     * stays the same while its settings change; [key] is one exact version. While a new version is
     * computed in the background, the slot's previous version stays on screen, and requests that
     * a newer one has replaced are skipped, so slider drags preview live without a backlog.
     */
    private fun effect(slot: String, key: String, compute: () -> Blur.Blurred): Blur.Blurred? {
        effectCache.get(key)?.let { return it }
        val ready = onEffectReady
        if (ready == null) {
            // Thumbnails and export: compute right here, so the output is always complete.
            if (interactive) latestEffect[slot]?.let { return it }
            return compute().also { remember(slot, key, it) }
        }
        // Editor: never block a frame.
        if (!interactive || latestEffect[slot] == null) {
            latestRequest[slot] = key
            if (pendingEffects.add(key)) {
                effectWorker.execute {
                    try {
                        // A newer version was asked for since: skip this one.
                        if (latestRequest[slot] != key) return@execute
                        remember(slot, key, compute())
                        ready()
                    } catch (_: OutOfMemoryError) {
                        effectCache.evictAll()
                    } finally {
                        pendingEffects.remove(key)
                    }
                }
            }
        }
        return latestEffect[slot]
    }

    /** The newest version requested per slot. */
    private val latestRequest = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun remember(baseKey: String, key: String, made: Blur.Blurred) {
        effectCache.put(key, made)
        if (latestEffect.size > 256) latestEffect.clear()
        latestEffect[baseKey] = made
    }

    /**
     * Set by the editor: effects (blur, shadows) are then computed on a background thread and this
     * is called when one is ready, so the canvas can redraw. Null means compute inline.
     */
    @Volatile var onEffectReady: (() -> Unit)? = null
    private val pendingEffects: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    // One shared background thread for every renderer (each editor visit used to start its own,
    // which then stayed alive for the rest of the app's life).
    private val effectWorker: java.util.concurrent.ExecutorService get() = SharedEffectWorker

    /** Blurred photos and shadow silhouettes, computed once and reused while dragging. */
    private val effectCache = object : android.util.LruCache<String, Blur.Blurred>(EFFECT_CACHE_KB) {
        override fun sizeOf(key: String, value: Blur.Blurred) = value.bitmap.byteCount / 1024
    }
    private val strokePath = Path()
    private val shapeBox = RectF()
    private val collageBox = RectF()
    private val srcF = RectF()
    private val shaderMatrix = android.graphics.Matrix()

    /**
     * Whether template placeholders look like placeholders (empty photo spots show a photo symbol,
     * sample text is faint). On in the editor and thumbnails; exports turn it off.
     */
    var showPlaceholders: Boolean = true

    /** Whether sample words are faint. Off in template previews, which show the design as it will look. */
    var faintSamples: Boolean = true

    /** An empty photo spot's color and its symbol's: soft tints of the design's own colors, else greys. */
    private fun spotColors(): Pair<Int, Int> {
        val palette = project?.palette.orEmpty()
        val back = palette[com.insula.gramtools.core.model.ColorRole.BACKGROUND]?.argb
        val accent = palette[com.insula.gramtools.core.model.ColorRole.ACCENT]?.argb
        val primary = palette[com.insula.gramtools.core.model.ColorRole.PRIMARY]?.argb
        if (back == null || accent == null || primary == null) return PLACEHOLDER to PLACEHOLDER_SYMBOL
        val spot = mixed(mixed(back, accent, 0.5f), primary, 0.14f)
        return spot to mixed(spot, primary, 0.5f)
    }

    private fun mixed(a: Int, b: Int, k: Float): Int {
        fun part(shift: Int) = ((a shr shift and 255) + ((b shr shift and 255) - (a shr shift and 255)) * k).roundToInt().coerceIn(0, 255)
        return (255 shl 24) or (part(16) shl 16) or (part(8) shl 8) or part(0)
    }

    /** A simple photo symbol (frame, mountains and sun) in the middle of an empty photo spot. */
    private fun drawPhotoSymbol(canvas: Canvas, w: Float, h: Float, opacity: Float, color: Int) {
        val size = minOf(w, h) * 0.28f
        if (size < 4f) return
        val cx = w / 2f
        val cy = h / 2f
        val half = size / 2f
        paint.reset()
        paint.isAntiAlias = true
        paint.color = color
        paint.alpha = (opacity * 255).roundToInt()
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = size * 0.07f
        paint.strokeJoin = Paint.Join.ROUND
        textRect.set(cx - half, cy - half * 0.8f, cx + half, cy + half * 0.8f)
        canvas.drawRoundRect(textRect, size * 0.12f, size * 0.12f, paint)
        paint.style = Paint.Style.FILL
        arcPath.reset()
        arcPath.moveTo(cx - half * 0.75f, cy + half * 0.55f)
        arcPath.lineTo(cx - half * 0.2f, cy - half * 0.05f)
        arcPath.lineTo(cx + half * 0.15f, cy + half * 0.3f)
        arcPath.lineTo(cx + half * 0.4f, cy + half * 0.1f)
        arcPath.lineTo(cx + half * 0.75f, cy + half * 0.55f)
        arcPath.close()
        canvas.drawPath(arcPath, paint)
        canvas.drawCircle(cx + half * 0.4f, cy - half * 0.35f, size * 0.09f, paint)
    }

    /** An empty video spot's mark: a play button. */
    private fun drawPlaySymbol(canvas: Canvas, w: Float, h: Float, opacity: Float, color: Int) {
        val size = minOf(w, h) * 0.28f
        if (size < 4f) return
        val cx = w / 2f
        val cy = h / 2f
        paint.reset()
        paint.isAntiAlias = true
        paint.color = color
        paint.alpha = (opacity * 255).roundToInt()
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = size * 0.07f
        canvas.drawCircle(cx, cy, size / 2f, paint)
        paint.style = Paint.Style.FILL
        arcPath.reset()
        arcPath.moveTo(cx - size * 0.12f, cy - size * 0.2f)
        arcPath.lineTo(cx + size * 0.22f, cy)
        arcPath.lineTo(cx - size * 0.12f, cy + size * 0.2f)
        arcPath.close()
        canvas.drawPath(arcPath, paint)
    }

    /** Where photos come from. Without one, image layers draw as neutral placeholders. */
    var images: ImageSource? = null

    /** Typefaces for text layers; null (or a missing font) falls back to the platform default. */
    var fonts: TypefaceSource? = null

    /** v20: frames of video layers (null: video layers show as an empty frame). */
    var videos: VideoFrames? = null

    /** The moment being drawn (for video frames). */
    private var frameTimeMs = 0L

    private val textLayouts = TextLayouts()
    private val textRect = RectF()
    private val arcPath = Path()

    fun render(
        canvas: Canvas,
        project: Project,
        region: ArtRect,
        timeMs: Long = 0,
        quality: RenderQuality = RenderQuality.PREVIEW,
        /** Output pixels per artboard pixel (editor zoom, thumbnail scale); photos decode to match. */
        pixelScale: Float = 1f,
        /** True while a finger is moving the view or an object: reuse cached effects instead of computing new ones. */
        interactive: Boolean = false,
        /**
         * Play layer animations (v19) at [timeMs]: presets move, wipe and fade layers, and layers
         * outside their time on screen are left out. False draws every layer at rest (editing).
         */
        animate: Boolean = false,
    ) {
        this.animate = animate && project.timeline.durationMs > 0
        // Playing: at a transition two photos or clips are on screen for a moment.
        val shown = if (this.animate) withTransitions(project) else project
        this.project = shown
        this.frameTimeMs = timeMs
        this.motionUnit = project.slideSize.width / 1080f
        images?.beginFrame()
        this.pixelScale = if (quality == RenderQuality.EXPORT) maxOf(pixelScale, 1f) else pixelScale
        this.interactive = interactive && quality != RenderQuality.EXPORT
        val count = canvas.save()
        canvas.translate(-region.left, -region.top)
        canvas.clipRect(region.left, region.top, region.right, region.bottom)

        bounds.set(0f, 0f, project.artboardWidth.toFloat(), project.artboardHeight.toFloat())
        val bg = project.background
        if (bg is Fill.ImageFill) drawImageBackground(canvas, bg, bounds)
        else if (configurePaint(bg, bounds, opacity = 1f)) canvas.drawRect(bounds, paint)
        // Slides with their own background (v17) cover the shared one on their part of the artboard.
        project.slides.forEachIndexed { i, slide ->
            val own = slide.background ?: return@forEachIndexed
            val r = project.slideRect(i)
            if (r.right < region.left || r.left > region.right) return@forEachIndexed
            bounds.set(r.left, r.top, r.right, r.bottom)
            if (own is Fill.ImageFill) drawImageBackground(canvas, own, bounds)
            else if (configurePaint(own, bounds, opacity = 1f)) canvas.drawRect(bounds, paint)
        }

        for (node in shown.layers) drawNode(canvas, node, timeMs, 1f)
        // Subtitles go over everything, playing or not: the line of the moment shown.
        if (project.timeline.durationMs > 0) project.subtitles?.let { s -> s.at(timeMs)?.let { drawNode(canvas, subtitle(s, it, project.slideSize), timeMs, 1f) } }
        canvas.restoreToCount(count)
    }

    /** The subtitle line drawn last, as the layer made of it: the same for every frame it's on screen. */
    private var lineKey: Any? = null
    private var lineLayer: TextNode? = null

    private fun subtitle(s: com.insula.gramtools.core.model.Subtitles, line: com.insula.gramtools.core.model.SubtitleLine, slide: com.insula.gramtools.core.model.PixelSize): TextNode {
        val typeface = fonts?.typeface(s.style.font) ?: Typeface.DEFAULT
        // The font too: one still being read when the line first showed has other measures afterwards.
        val key = listOf(line.text, s.style, s.place, slide, typeface)
        lineLayer?.let { if (lineKey == key) return it }
        return s.layer(line, slide) { textLayouts.get(it, typeface, bold = null).height.coerceAtLeast(1f) }.also {
            lineKey = key
            lineLayer = it
        }
    }

    /** The design whose transitions were worked out last, and what they made of it: the same for every frame until it's edited. */
    private var plain: Project? = null
    private var joined: Project? = null

    private fun withTransitions(project: Project): Project {
        joined?.let { if (plain === project) return it }
        return com.insula.gramtools.core.model.Transitions.shown(project).also {
            plain = project
            joined = it
        }
    }

    /** Draws a node in its parent's coordinate space. Group children are relative to the group's top-left. */
    /**
     * A paint that mixes a layer in with [mode]. Android 10+ has every mode; Android 8–9 has the
     * classic ones, and other modes draw as Normal there (null).
     */
    private fun blendPaint(mode: com.insula.gramtools.core.model.BlendMode): Paint? {
        val p = Paint()
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            p.blendMode = when (mode) {
                com.insula.gramtools.core.model.BlendMode.NORMAL -> return null
                com.insula.gramtools.core.model.BlendMode.MULTIPLY -> android.graphics.BlendMode.MULTIPLY
                com.insula.gramtools.core.model.BlendMode.SCREEN -> android.graphics.BlendMode.SCREEN
                com.insula.gramtools.core.model.BlendMode.OVERLAY -> android.graphics.BlendMode.OVERLAY
                com.insula.gramtools.core.model.BlendMode.DARKEN -> android.graphics.BlendMode.DARKEN
                com.insula.gramtools.core.model.BlendMode.LIGHTEN -> android.graphics.BlendMode.LIGHTEN
                com.insula.gramtools.core.model.BlendMode.COLOR_DODGE -> android.graphics.BlendMode.COLOR_DODGE
                com.insula.gramtools.core.model.BlendMode.COLOR_BURN -> android.graphics.BlendMode.COLOR_BURN
                com.insula.gramtools.core.model.BlendMode.HARD_LIGHT -> android.graphics.BlendMode.HARD_LIGHT
                com.insula.gramtools.core.model.BlendMode.SOFT_LIGHT -> android.graphics.BlendMode.SOFT_LIGHT
                com.insula.gramtools.core.model.BlendMode.DIFFERENCE -> android.graphics.BlendMode.DIFFERENCE
                com.insula.gramtools.core.model.BlendMode.EXCLUSION -> android.graphics.BlendMode.EXCLUSION
                com.insula.gramtools.core.model.BlendMode.HUE -> android.graphics.BlendMode.HUE
                com.insula.gramtools.core.model.BlendMode.SATURATION -> android.graphics.BlendMode.SATURATION
                com.insula.gramtools.core.model.BlendMode.COLOR -> android.graphics.BlendMode.COLOR
                com.insula.gramtools.core.model.BlendMode.LUMINOSITY -> android.graphics.BlendMode.LUMINOSITY
            }
            return p
        }
        val legacy = when (mode) {
            com.insula.gramtools.core.model.BlendMode.MULTIPLY -> android.graphics.PorterDuff.Mode.MULTIPLY
            com.insula.gramtools.core.model.BlendMode.SCREEN -> android.graphics.PorterDuff.Mode.SCREEN
            com.insula.gramtools.core.model.BlendMode.OVERLAY -> android.graphics.PorterDuff.Mode.OVERLAY
            com.insula.gramtools.core.model.BlendMode.DARKEN -> android.graphics.PorterDuff.Mode.DARKEN
            com.insula.gramtools.core.model.BlendMode.LIGHTEN -> android.graphics.PorterDuff.Mode.LIGHTEN
            else -> return null
        }
        p.xfermode = android.graphics.PorterDuffXfermode(legacy)
        return p
    }

    private var animate = false
    private var motionUnit = 1f
    private val irisPath = Path()
    /** For the shape being drawn: how much of its line or outline is drawn on (null = all). */
    private var shapeTrim: Float? = null
    /** For the arrow being drawn: how far its dashes have marched. */
    private var dashPhase = 0f

    private fun drawNode(canvas: Canvas, node: Node, timeMs: Long, parentScale: Float) {
        if (node.hidden) return
        // v19 animation on top of the layer's own pose; null = not on screen at this moment.
        val motion = if (animate && node.animation != null) {
            com.insula.gramtools.core.model.Motions.stateAt(node.animation, timeMs, project?.timeline?.durationMs ?: 0L, motionUnit) ?: return
        } else null
        if (motion != null && motion.blur > 0.5f) {
            drawBlurred(canvas, node, timeMs, parentScale, motion)
            return
        }
        drawPosed(canvas, node, timeMs, parentScale, motion, 1f)
    }

    /** Blur-in/out: soft copies around the layer (cheap on the GPU, and only for a moment). */
    private fun drawBlurred(canvas: Canvas, node: Node, timeMs: Long, parentScale: Float, motion: com.insula.gramtools.core.model.MotionState) {
        val r = motion.blur * 0.6f
        val still = motion.copy(blur = 0f)
        drawPosed(canvas, node, timeMs, parentScale, still, 0.35f)
        for (i in 0 until BLUR_COPIES) {
            val a = 2.0 * Math.PI * i / BLUR_COPIES
            drawPosed(canvas, node, timeMs, parentScale, still.copy(dx = still.dx + (r * kotlin.math.cos(a)).toFloat(), dy = still.dy + (r * kotlin.math.sin(a)).toFloat()), 0.22f)
        }
    }

    private fun drawPosed(canvas: Canvas, node: Node, timeMs: Long, parentScale: Float, motion: com.insula.gramtools.core.model.MotionState?, alpha: Float) {
        val opacity = (node.opacity.valueAt(timeMs) * (motion?.opacity ?: 1f) * alpha).coerceIn(0f, 1f)
        if (opacity <= 0f) return

        val t = node.transform
        val position = t.position.valueAt(timeMs)
        // Unrolling scales from an edge (applied below, in the layer's own space); other scaling from the middle.
        val edge = motion?.edge
        val scale = t.scale.valueAt(timeMs).let { if (motion == null || edge != null) it else com.insula.gramtools.core.model.Vec2(it.x * motion.scaleX, it.y * motion.scaleY) }
        val rotation = t.rotation.valueAt(timeMs) + (motion?.rotation ?: 0f)
        val w = node.size.width
        val h = node.size.height

        val count = canvas.save()
        canvas.translate(position.x + (motion?.dx ?: 0f), position.y + (motion?.dy ?: 0f))
        canvas.rotate(rotation)
        canvas.scale(scale.x, scale.y)
        canvas.translate(-t.pivot.x * w, -t.pivot.y * h)
        if (motion != null) {
            if (motion.nudge != 0f) canvas.translate(motion.nudge, 0f)
            if (edge != null) {
                val (ex, ey) = when (edge) {
                    com.insula.gramtools.core.model.MotionDirection.LEFT -> 0f to h / 2f
                    com.insula.gramtools.core.model.MotionDirection.RIGHT -> w to h / 2f
                    com.insula.gramtools.core.model.MotionDirection.UP -> w / 2f to 0f
                    com.insula.gramtools.core.model.MotionDirection.DOWN -> w / 2f to h
                }
                canvas.scale(motion.scaleX, motion.scaleY, ex, ey)
            }
            motion.iris?.takeIf { it < 1f }?.let { f ->
                // A circle opening from the middle until it reaches the corners.
                irisPath.reset()
                irisPath.addCircle(w / 2f, h / 2f, f * kotlin.math.hypot(w, h) / 2f, Path.Direction.CW)
                canvas.clipPath(irisPath)
            }
        }
        shapeTrim = motion?.trim?.takeIf { it < 1f }
        dashPhase = motion?.dashPhase ?: 0f
        motion?.reveal?.takeIf { it.fraction < 1f }?.let { wipe ->
            // A wipe shows the part of the layer the edge has passed; room is left for outlines and shadows.
            val f = wipe.fraction.coerceIn(0f, 1f)
            val big = maxOf(w, h)
            when (wipe.direction) {
                com.insula.gramtools.core.model.MotionDirection.RIGHT -> canvas.clipRect(-big, -big, f * w, h + big)
                com.insula.gramtools.core.model.MotionDirection.LEFT -> canvas.clipRect(w - f * w, -big, w + big, h + big)
                com.insula.gramtools.core.model.MotionDirection.DOWN -> canvas.clipRect(-big, -big, w + big, f * h)
                com.insula.gramtools.core.model.MotionDirection.UP -> canvas.clipRect(-big, h - f * h, w + big, h + big)
            }
        }
        val split = motion?.pieces

        // Blend modes: draw the layer into its own buffer, then mix it with what's beneath.
        if (node.blend != com.insula.gramtools.core.model.BlendMode.NORMAL) {
            blendPaint(node.blend)?.let { canvas.saveLayer(null, it) }
        }
        when (node) {
            is ShapeNode -> drawShape(canvas, node, opacity, parentScale * maxOf(abs(scale.x), abs(scale.y)))
            is ImageNode -> drawImage(canvas, node, opacity, parentScale * maxOf(abs(scale.x), abs(scale.y)))
            is TextNode -> {
                if (split != null) drawTextPieces(canvas, node, opacity, parentScale * maxOf(abs(scale.x), abs(scale.y)), split)
                else drawText(canvas, node, opacity, parentScale * maxOf(abs(scale.x), abs(scale.y)))
            }
            is GroupNode -> {
                // A group's opacity applies to its children as one image.
                if (opacity < 1f) canvas.saveLayerAlpha(null, (opacity * 255).roundToInt())
                for (child in node.children) drawNode(canvas, child, timeMs, parentScale * maxOf(abs(scale.x), abs(scale.y)))
            }
            is com.insula.gramtools.core.model.CollageNode -> {
                // Like a group: one opacity for the whole collage; its background shows in the gaps and margin.
                if (opacity < 1f) canvas.saveLayerAlpha(null, (opacity * 255).roundToInt())
                node.background?.let { fill ->
                    collageBox.set(0f, 0f, w, h)
                    // A photo backdrop (e.g. the first photo, blurred) fills the collage's box.
                    if (fill is Fill.ImageFill) drawImageBackground(canvas, fill, collageBox)
                    else if (configurePaint(fill, collageBox, opacity = 1f)) canvas.drawRect(collageBox, paint)
                }
                val childScale = parentScale * maxOf(abs(scale.x), abs(scale.y))
                for (i in node.cells.indices) drawNode(canvas, node.cellForDrawing(i), timeMs, childScale)
            }
        }
        canvas.restoreToCount(count)
    }

    /**
     * Text, in this order: shadow, background box, line highlights, outline, fill. Drawn in the
     * layer's box with lines starting at its top.
     */
    private fun drawText(canvas: Canvas, node: TextNode, opacityIn: Float, scale: Float) {
        // Placeholder text (sample words in a template) shows faintly until it's replaced.
        val opacity = if (node.placeholder && showPlaceholders && faintSamples) opacityIn * PLACEHOLDER_TEXT_ALPHA else opacityIn
        val style = node.style
        val typeface = fonts?.typeface(style.font) ?: Typeface.DEFAULT
        val fixedBox = style.background?.takeIf { it.keepSize && style.curve == 0f }
        if (fixedBox != null) {
            // The box is the layer itself; the text wraps inside it (padding as margins), centered.
            drawTextBox(canvas, fixedBox, 0f, 0f, node.size.width, node.size.height, RectF(0f, 0f, node.size.width, node.size.height), opacity, scale, node.id)
            // Padding is a margin inside the box. It can take at most 3/4 of the box, so there is always
            // room for the words (very large padding is scaled back evenly).
            val bw = node.size.width
            val bh = node.size.height
            val padX = fixedBox.left + fixedBox.right
            val padY = fixedBox.top + fixedBox.bottom
            val kx = if (padX > bw * 0.75f) bw * 0.75f / padX else 1f
            val ky = if (padY > bh * 0.75f) bh * 0.75f / padY else 1f
            val left = fixedBox.left * kx
            val top = fixedBox.top * ky
            val innerW = (bw - padX * kx).coerceAtLeast(1f)
            val room = (bh - padY * ky).coerceAtLeast(1f)
            val innerBold = if (node.formats.any { it.bold }) fonts?.typeface(style.font.copy(weight = (style.font.weight + 300).coerceAtMost(900))) else null
            fun laidHeight(width: Float) =
                textLayouts.get(node.copy(size = com.insula.gramtools.core.model.Size(width, bh), style = style.copy(background = null)), typeface, bold = innerBold).height
            // Text that doesn't fit is shrunk to fit (re-wrapped at the larger width it would have),
            // so it never spills out of the box; the stored text size is unchanged.
            var fit = 1f
            var textH = laidHeight(innerW)
            if (textH > room) {
                var lo = 0.05f
                var hi = 1f
                repeat(7) {
                    val mid = (lo + hi) / 2f
                    if (laidHeight(innerW / mid) * mid <= room) lo = mid else hi = mid
                }
                fit = lo
                textH = laidHeight(innerW / fit)
            }
            val inner = node.copy(size = com.insula.gramtools.core.model.Size(innerW / fit, textH), style = style.copy(background = null))
            val count = canvas.save()
            canvas.translate(left, top + (room - textH * fit) / 2f)
            if (fit < 1f) canvas.scale(fit, fit)
            drawText(canvas, inner, opacity, scale * fit)
            canvas.restoreToCount(count)
            return
        }
        val boldFace = if (node.formats.any { it.bold }) fonts?.typeface(style.font.copy(weight = (style.font.weight + 300).coerceAtMost(900))) else null
        val laid = textLayouts.get(node, typeface, bold = boldFace)
        val w = node.size.width
        val h = node.size.height
        val tp = laid.paint

        val backing = textPass != TextPass.LETTERS
        val letters = textPass != TextPass.BACKING
        if (backing) style.shadow?.let { shadow -> drawTextShadow(canvas, node, laid, boldFace, shadow, opacity, scale) }

        if (!laid.curved && backing) {
            style.background?.let { bg ->
                var left = Float.MAX_VALUE
                var right = -Float.MAX_VALUE
                for (i in 0 until laid.layout.lineCount) {
                    left = minOf(left, laid.layout.getLineLeft(i))
                    right = maxOf(right, laid.layout.getLineRight(i))
                }
                if (right > left) {
                    // The gradient spans the whole padded box (not just the lines), matching its on-canvas handles.
                    drawTextBox(
                        canvas, bg, left - bg.left, -bg.top, right + bg.right, laid.layout.height + bg.bottom,
                        RectF(-bg.left, -bg.top, w + bg.right, laid.layout.height + bg.bottom), opacity, scale, node.id,
                    )
                }
            }
            style.highlight?.let { hl ->
                // One gradient across the whole text box, shared by every line's marker.
                if (!configurePaint(hl.paint, RectF(0f, 0f, w, laid.layout.height.toFloat()), opacity)) return@let
                for (i in 0 until laid.layout.lineCount) {
                    val l = laid.layout.getLineLeft(i)
                    val r = laid.layout.getLineRight(i)
                    if (r <= l) continue
                    textRect.set(l - hl.padding, laid.layout.getLineTop(i).toFloat(), r + hl.padding, laid.layout.getLineBottom(i).toFloat())
                    canvas.drawRect(textRect, paint)
                }
            }
        }

        if (!laid.curved && backing) drawMarks(canvas, node, laid, opacity, onTop = false)

        // Outline under the fill: OUTSIDE shows only outside the letters; CENTER straddles them.
        style.stroke?.takeIf { it.width > 0f && letters }?.let { stroke ->
            bounds.set(0f, 0f, w, h)
            if (!configurePaint(stroke.paint, bounds, opacity)) return@let
            tp.shader = paint.shader
            tp.color = paint.color
            tp.alpha = paint.alpha
            tp.style = Paint.Style.STROKE
            tp.strokeJoin = Paint.Join.ROUND
            tp.strokeWidth = if (stroke.position == com.insula.gramtools.core.model.BorderPosition.OUTSIDE) stroke.width * 2f else stroke.width
            drawLaidOut(canvas, laid, w)
        }

        bounds.set(0f, 0f, w, h)
        if (letters && configurePaint(style.fill, bounds, opacity)) {
            tp.style = Paint.Style.FILL
            tp.shader = paint.shader
            tp.color = paint.color
            tp.alpha = paint.alpha
            drawLaidOut(canvas, laid, w)
            tp.shader = null
        }
        if (!laid.curved && backing) {
            drawFormatLines(canvas, node, laid, opacity)
            drawMarks(canvas, node, laid, opacity, onTop = true)
        }
    }

    /** Which parts of a text layer [drawText] draws: everything, or (for pieces) the backing once and the letters per piece. */
    private enum class TextPass { ALL, BACKING, LETTERS }

    private var textPass = TextPass.ALL

    /**
     * Text animated letter by letter, word by word or line by line. The box, highlights, marks,
     * underlines and shadow are drawn once (fading in with the text); then each piece's letters are
     * drawn on their own (the rest hidden, nothing cut), with the piece's own move, turn and fade.
     * Curved text and fixed-size text boxes animate as one piece.
     */
    private fun drawTextPieces(canvas: Canvas, node: TextNode, opacity: Float, scale: Float, pieces: com.insula.gramtools.core.model.TextPieces) {
        val style = node.style
        val fixed = style.background?.keepSize == true && style.curve == 0f
        val laid = if (fixed) null else {
            val typeface = fonts?.typeface(style.font) ?: Typeface.DEFAULT
            val boldFace = if (node.formats.any { it.bold }) fonts?.typeface(style.font.copy(weight = (style.font.weight + 300).coerceAtMost(900))) else null
            textLayouts.get(node, typeface, bold = boldFace)
        }
        val windows = if (laid == null || laid.curved) emptyList() else TextPieceWindows.of(laid, pieces.split)
        if (laid == null || windows.isEmpty()) {
            drawPiece(canvas, node, opacity, scale, pieces.stateOf(0, 1), RectF(0f, 0f, node.size.width, node.size.height))
            return
        }
        val states = windows.indices.map { pieces.stateOf(it, windows.size) }
        try {
            // The backing shows as the pieces arrive (or leave).
            val shown = states.sumOf { it.opacity.coerceIn(0f, 1f).toDouble() }.toFloat() / states.size
            textPass = TextPass.BACKING
            if (shown > 0f) drawText(canvas, node, opacity * shown, scale)
            textPass = TextPass.LETTERS
            windows.forEachIndexed { k, win ->
                laid.showOnly(win.lineStart, win.lineEnd)
                drawPiece(canvas, node, opacity, scale, states[k], win.glyphs, win.left, win.right)
            }
        } finally {
            laid.showAll()
            textPass = TextPass.ALL
        }
    }

    private fun drawPiece(
        canvas: Canvas, node: TextNode, opacity: Float, scale: Float, st: com.insula.gramtools.core.model.MotionState, glyphs: RectF,
        left: Float = -1e6f, right: Float = 1e6f,
    ) {
        val o = opacity * st.opacity
        if (o <= 0f) return
        val count = canvas.save()
        canvas.translate(st.dx, st.dy)
        val cx = glyphs.centerX()
        val cy = glyphs.centerY()
        if (st.rotation != 0f || st.scaleX != 1f || st.scaleY != 1f) {
            canvas.translate(cx, cy)
            canvas.rotate(st.rotation)
            canvas.scale(st.scaleX, st.scaleY)
            canvas.translate(-cx, -cy)
        }
        st.reveal?.takeIf { it.fraction < 1f }?.let { wipe ->
            // A wipe runs across this piece's own letters (with room for tall letters and outlines).
            val f = wipe.fraction.coerceIn(0f, 1f)
            val far = 1e6f
            when (wipe.direction) {
                com.insula.gramtools.core.model.MotionDirection.RIGHT -> canvas.clipRect(-far, -far, glyphs.left + glyphs.width() * f, far)
                com.insula.gramtools.core.model.MotionDirection.LEFT -> canvas.clipRect(glyphs.right - glyphs.width() * f, -far, far, far)
                com.insula.gramtools.core.model.MotionDirection.DOWN -> canvas.clipRect(-far, -far, far, glyphs.top + glyphs.height() * f)
                com.insula.gramtools.core.model.MotionDirection.UP -> canvas.clipRect(-far, glyphs.bottom - glyphs.height() * f, far, far)
            }
        }
        // Neighbours on the same line meet half way; nothing is cut above or below.
        if (left > -1e6f || right < 1e6f) canvas.clipRect(left, -1e6f, right, 1e6f)
        drawText(canvas, node, o, scale)
        canvas.restoreToCount(count)
    }

    /** Highlights on parts of the text: a band behind (or over) exactly those characters on each line. */
    private fun drawMarks(canvas: Canvas, node: TextNode, laid: LaidOutText, opacity: Float, onTop: Boolean) {
        for (mark in node.marks) {
            if (mark.onTop != onTop) continue
            forEachLineSpan(laid, node.text.length, mark.start, mark.end) { l, r, top, bottom, _ ->
                // Sits on the bottom of the line, [size] of its height (a marker swipe below 1).
                val hgt = (bottom - top) * mark.size.coerceIn(0.05f, 2f)
                textRect.set(l - mark.padX + mark.offsetX, bottom - hgt - mark.padY + mark.offsetY, r + mark.padX + mark.offsetX, bottom + mark.padY + mark.offsetY)
                if (configurePaint(mark.fill, RectF(textRect), opacity * mark.opacity.coerceIn(0f, 1f))) {
                    val count = canvas.save()
                    if (mark.angle != 0f) canvas.rotate(mark.angle, textRect.centerX(), textRect.centerY())
                    canvas.drawRoundRect(textRect, mark.cornerRadius, mark.cornerRadius, paint)
                    canvas.restoreToCount(count)
                }
            }
        }
    }

    /** Underline and strike lines of text formats, in their own color and thickness (over the words). */
    private fun drawFormatLines(canvas: Canvas, node: TextNode, laid: LaidOutText, opacity: Float) {
        val size = node.style.size
        val textColor = when (val f = node.style.fill) {
            is Fill.Solid -> f.color
            is Fill.LinearGradient -> f.stops.first().color
            is Fill.RadialGradient -> f.stops.first().color
            is Fill.SweepGradient -> f.stops.first().color
            else -> com.insula.gramtools.core.model.Color.Black
        }
        for (f in node.formats) {
            if (!f.underline && !f.strike) continue
            forEachLineSpan(laid, node.text.length, f.start, f.end) { l, r, _, _, baseline ->
                if (f.underline) {
                    val thick = maxOf(1f, size * 0.06f * f.underlineThickness)
                    linePaint((f.underlineColor ?: textColor).argb, opacity)
                    val y = baseline + size * 0.1f * f.underlineOffset
                    canvas.drawRect(l, y, r, y + thick, paint)
                }
                if (f.strike) {
                    val thick = maxOf(1f, size * 0.06f * f.strikeThickness)
                    linePaint((f.strikeColor ?: textColor).argb, opacity)
                    val y = baseline - size * (0.3f + 0.25f * f.strikeOffset)
                    canvas.drawRect(l, y - thick / 2f, r, y + thick / 2f, paint)
                }
            }
        }
    }

    private fun linePaint(argb: Int, opacity: Float) {
        paint.reset()
        paint.isAntiAlias = true
        paint.color = argb
        paint.alpha = (android.graphics.Color.alpha(argb) * opacity).roundToInt()
    }

    /** For each line that characters [start, end) touch: their left and right edges, line top, bottom and baseline. */
    private inline fun forEachLineSpan(laid: LaidOutText, len: Int, start: Int, end: Int, block: (Float, Float, Float, Float, Float) -> Unit) {
        val layout = laid.layout
        val s = start.coerceIn(0, len)
        val e = end.coerceIn(0, len)
        if (e <= s) return
        for (line in layout.getLineForOffset(s)..layout.getLineForOffset(e - 1)) {
            val ls = maxOf(s, layout.getLineStart(line))
            val le = minOf(e, layout.getLineEnd(line))
            if (le <= ls) continue
            val a = layout.getPrimaryHorizontal(ls)
            val b = if (le >= layout.getLineEnd(line)) layout.getLineRight(line) else layout.getPrimaryHorizontal(le)
            if (b == a) continue
            block(minOf(a, b), maxOf(a, b), layout.getLineTop(line).toFloat(), layout.getLineBottom(line).toFloat(), layout.getLineBaseline(line).toFloat())
        }
    }

    /** Draws the text as laid out, or along an arc when curved. */
    private fun drawLaidOut(canvas: Canvas, laid: LaidOutText, width: Float) {
        if (!laid.curved) {
            laid.layout.draw(canvas)
            return
        }
        val r = laid.arcRadius
        val sweepDeg = Math.toDegrees(laid.arcSweep.toDouble()).toFloat()
        val cx = width / 2f
        val size = laid.style.size
        arcPath.reset()
        if (laid.style.curve > 0f) {
            // Arches upward: the circle's center is below the text.
            val top = size
            textRect.set(cx - r, top, cx + r, top + 2 * r)
            arcPath.addArc(textRect, 270f - sweepDeg / 2f, sweepDeg)
        } else {
            // Bends downward like a smile: the circle's center is above the text.
            val bottom = laid.height - laid.paint.descent()
            textRect.set(cx - r, bottom - 2 * r, cx + r, bottom)
            arcPath.addArc(textRect, 90f + sweepDeg / 2f, -sweepDeg)
        }
        canvas.drawTextOnPath(laid.text, arcPath, 0f, 0f, laid.paint)
    }

    /**
     * The box behind text, drawn like a shape: its shadow, its fill (rounded rectangle or oval),
     * then its border. [gradientArea] is where a gradient fill spans, in the same coordinates.
     */
    private fun drawTextBox(
        canvas: Canvas, bg: com.insula.gramtools.core.model.TextBackground,
        left: Float, top: Float, right: Float, bottom: Float, gradientArea: RectF, opacity: Float, scale: Float,
        owner: String,
    ) {
        val bw = right - left
        val bh = bottom - top
        if (bw <= 0f || bh <= 0f) return
        val mask = if (bg.ellipse) MaskShape.ELLIPSE else MaskShape.RECT
        val count = canvas.save()
        canvas.translate(left, top)
        bg.shadow?.let { drawShadow(canvas, it, mask, bw, bh, bg.cornerRadius, opacity, scale, slot = "box:$owner") }
        gradientArea.offset(-left, -top)
        if (configurePaint(bg.paint, gradientArea, opacity)) {
            textRect.set(0f, 0f, bw, bh)
            if (bg.ellipse) canvas.drawOval(textRect, paint) else canvas.drawRoundRect(textRect, bg.cornerRadius, bg.cornerRadius, paint)
        }
        bg.border?.let { drawBorder(canvas, it, mask, bw, bh, bg.cornerRadius, opacity) }
        canvas.restoreToCount(count)
    }

    /** A soft text shadow: the letters' silhouette, blurred once (in the background in the editor). */
    private fun drawTextShadow(canvas: Canvas, node: TextNode, laid: LaidOutText, boldFace: Typeface?, shadow: Shadow, opacity: Float, scale: Float) {
        val w = node.size.width
        // The silhouette's size depends only on the laid-out text, never on the box height, so a
        // box resized out of step with its text can't stretch the shadow.
        val h = laid.height
        val pad = shadow.blur * 2f + 4f
        val px = quantize((pixelScale * scale).coerceIn(0.05f, 1f).let { k -> minOf(k, MAX_SHADOW_PX / maxOf(w, h)) })
        // Bold and italic words are wider: without them the shadow's letters would sit beside the words'.
        val shaped = node.formats.filter { it.bold || it.italic }
        val face = System.identityHashCode(laid.paint.typeface)
        val base = "tsh:${node.text.hashCode()}:${shaped.hashCode()}:$face:${System.identityHashCode(boldFace)}:${node.style.copy(fill = Fill.Solid(Color.Black)).hashCode()}:${w.roundToInt()}x${h.roundToInt()}:${shadow.blur.roundToInt()}:${shadow.paint.hashCode()}"
        val blurred = effect("tsh:${node.id}", "$base:$px") {
            val bw = maxOf(1, ((w + 2 * pad) * px).roundToInt())
            val bh = maxOf(1, ((h + 2 * pad) * px).roundToInt())
            val silhouette = android.graphics.Bitmap.createBitmap(bw, bh, android.graphics.Bitmap.Config.ARGB_8888)
            val c = Canvas(silhouette)
            c.scale(px, px)
            c.translate(pad, pad)
            // Its own layout and paint: this may run on a background thread.
            val copy = TextLayouts.build(laid.text, laid.style, laid.paint.typeface, maxOf(1, w.roundToInt()), shaped, boldFace)
            // Only color/gradient: this paint also carries the font and size, so it must not be reset.
            val tint = Paint()
            configurePaint(shadow.paint, RectF(0f, 0f, w, h), 1f, tint)
            copy.paint.shader = tint.shader
            copy.paint.color = tint.color
            val shape = copy.style.stroke
            if (shape != null && shape.width > 0f) {
                copy.paint.style = Paint.Style.FILL_AND_STROKE
                copy.paint.strokeWidth = shape.width * 2f
            }
            if (copy.curved) {
                val holder = DocumentRenderer()
                holder.drawLaidOut(c, copy, w)
            } else {
                copy.layout.draw(c)
            }
            Blur.blurred(silhouette, shadow.blur * px)
        } ?: return
        paint.reset()
        paint.isFilterBitmap = true
        paint.alpha = (opacity * 255).roundToInt()
        textRect.set(-pad + shadow.offset.x, -pad + shadow.offset.y, w + pad + shadow.offset.x, h + pad + shadow.offset.y)
        canvas.drawBitmap(blurred.bitmap, null, textRect, paint)
    }

    private fun drawImage(canvas: Canvas, node: ImageNode, opacity: Float, scale: Float) {
        val w = node.size.width
        val h = node.size.height
        // With its background removed, the shadow falls from what's left of the photo, not from its frame.
        if (node.cutFrom != null) node.shadow?.let { drawCutShadow(canvas, node, it, w, h, opacity, scale) }
        else node.shadow?.let { drawShadow(canvas, it, node.mask, w, h, node.cornerRadius, opacity, scale, node.maskSides, node.maskInner, node.maskSquare, slot = node.id, grow = node.border.reach()) }
        val count = canvas.save()
        // Rectangles (rounded or not) and ovals are painted as that shape filled with the photo, so
        // only a rectangle clip is needed (almost free on the GPU); other shapes need a shape clip.
        val simple = simpleShape(node.mask, w, h, node.cornerRadius, node.maskSquare, shapeBox)
        if (simple != null) {
            canvas.clipRect(0f, 0f, w, h)
        } else {
            canvas.clipPath(maskPath(node.mask, w, h, node.cornerRadius, maskPath, node.maskSides, node.maskInner, node.maskSquare))
        }
        val asset = project?.assets?.get(node.assetId)
        val px = pixelScale * scale
        bounds.set(0f, 0f, w, h)
        @Suppress("DEPRECATION") // the EdgeType overload is the one available on Android 8+
        if (canvas.quickReject(bounds, Canvas.EdgeType.AA)) {
            // Entirely off screen: don't load it or spend this frame's photo memory on it.
            canvas.restoreToCount(count)
            return
        }
        val clip = node.video
        val bitmap = asset?.let {
            val minW = (w * px / node.crop.width).toInt()
            val minH = (h * px / node.crop.height).toInt()
            if (clip != null) {
                // A video layer: the clip's frame for this moment (its time on screen starts at the layer's start).
                val local = frameTimeMs - (node.animation?.startMs ?: 0L)
                videos?.frame(it, clip.sourceAt(local, it.durationMs.coerceAtLeast(1L)), minW, minH)
            } else {
                images?.bitmap(it, minW, minH)
            }
        }
        if (bitmap == null) {
            val (spot, symbol) = if (node.placeholder && asset == null) spotColors() else PLACEHOLDER to PLACEHOLDER_SYMBOL
            paint.reset()
            paint.color = spot
            paint.alpha = (opacity * 255).roundToInt()
            paint.isAntiAlias = true
            if (simple != null) drawSimpleShape(canvas, node.mask, simple, shapeBox, paint) else canvas.drawRect(0f, 0f, w, h, paint)
            if (node.placeholder && asset == null && showPlaceholders) {
                if (clip != null) drawPlaySymbol(canvas, w, h, opacity, symbol) else drawPhotoSymbol(canvas, w, h, opacity, symbol)
            }
        } else {
            if (node.flipX || node.flipY) canvas.scale(if (node.flipX) -1f else 1f, if (node.flipY) -1f else 1f, w / 2f, h / 2f)
            // Blur radius converted from artboard pixels into this bitmap's pixels.
            val bitmapPerArtboard = bitmap.width * node.crop.width / w
            val effectBlur = node.blur?.takeIf { it.amount > 0.5f }
            val drawn = if (effectBlur == null) bitmap else {
                // A video's frames change: its blur is worked out per frame.
                val frameKey = if (clip != null) ":" + bitmap.generationId else ""
                effect("blur:${node.id}", "blur:${node.assetId}$frameKey:$effectBlur:${bitmap.width}x${bitmap.height}") {
                    if (clip != null) Blur.apply(bitmap, effectBlur, bitmapPerArtboard, node.crop, Blur.VIDEO_WORK_RADIUS)
                    else Blur.apply(bitmap, effectBlur, bitmapPerArtboard, node.crop)
                }
                    ?.bitmap ?: bitmap // not ready yet: sharp for a moment
            }
            src.set(
                (node.crop.left * drawn.width).roundToInt().coerceIn(0, drawn.width - 1),
                (node.crop.top * drawn.height).roundToInt().coerceIn(0, drawn.height - 1),
                (node.crop.right * drawn.width).roundToInt().coerceIn(1, drawn.width),
                (node.crop.bottom * drawn.height).roundToInt().coerceIn(1, drawn.height),
            )
            bounds.set(0f, 0f, w, h)
            paint.reset()
            paint.isFilterBitmap = true
            paint.isAntiAlias = true
            paint.alpha = (opacity * 255).roundToInt()
            paint.colorFilter = filterFor(node.filter, node.adjust)
            val plainRect = simple == 0f && node.mask == MaskShape.RECT && !(node.maskSquare && w != h)
            if (simple == null || plainRect) {
                canvas.drawBitmap(drawn, src, bounds, paint)
            } else {
                // The photo as the shape's paint: crop area mapped onto the frame.
                val shader = android.graphics.BitmapShader(drawn, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP)
                srcF.set(src)
                shaderMatrix.setRectToRect(srcF, bounds, android.graphics.Matrix.ScaleToFit.FILL)
                shader.setLocalMatrix(shaderMatrix)
                paint.shader = shader
                drawSimpleShape(canvas, node.mask, simple, shapeBox, paint)
                paint.shader = null
            }
        }
        canvas.restoreToCount(count)
        node.border?.let { drawBorder(canvas, it, node.mask, w, h, node.cornerRadius, opacity, node.maskSides, node.maskInner, node.maskSquare) }
    }

    /** Fills an oval, or a rectangle with corner radius [r], over [box]. */
    private fun drawSimpleShape(canvas: Canvas, mask: MaskShape, r: Float, box: RectF, p: Paint) {
        when {
            mask == MaskShape.ELLIPSE -> canvas.drawOval(box, p)
            r > 0f -> canvas.drawRoundRect(box, r, r, p)
            else -> canvas.drawRect(box, p)
        }
    }

    /** [bitmap] blurred by [radius] (its own pixels), cached; or the bitmap itself when no blur. */
    private fun blurredOrSelf(bitmap: android.graphics.Bitmap, radius: Float, base: String): Pair<android.graphics.Bitmap, Float> {
        if (radius < 0.5f) return bitmap to 1f
        // Keyed by photo and decoded size, so it is computed once per size rather than per bitmap object.
        val b = effect("img:$base", "img:$base:${bitmap.width}x${bitmap.height}") { Blur.blurred(bitmap, radius) }
            ?: return bitmap to 1f // not ready yet: sharp for a moment
        return b.bitmap to b.scale
    }

    /** How far [this] border reaches past the layer's outline: all of it outside, half of it centred. */
    private fun Border?.reach(): Float = when (this?.position) {
        BorderPosition.OUTSIDE -> width
        BorderPosition.CENTER -> width / 2f
        else -> 0f
    }

    /**
     * A border of exactly [Border.width], placed by [Border.position]: inside the outline (stroke
     * twice as wide, clipped to the shape), outside it (same, clipped away from the shape), or centered.
     */
    private fun drawBorder(
        canvas: Canvas, border: Border, mask: MaskShape, w: Float, h: Float, corner: Float, opacity: Float,
        sides: Int = 5, inner: Float = 0.45f, square: Boolean = false,
    ) {
        if (border.width <= 0f) return
        // Rectangles and circles: an inside or outside border is the same as a centered stroke on
        // the outline moved in or out by half the width, with no clip (clips are slow on the GPU).
        val r = simpleShape(mask, w, h, corner, square, shapeBox)
        val half = border.width / 2f
        val circle = mask == MaskShape.ELLIPSE && kotlin.math.abs(shapeBox.width() - shapeBox.height()) < 0.5f
        if (r != null && (mask == MaskShape.RECT || circle) && border.position != BorderPosition.CENTER &&
            (border.position == BorderPosition.OUTSIDE ||
                (border.width < minOf(shapeBox.width(), shapeBox.height()) / 2f && (r == 0f || r >= half)))
        ) {
            if (!configurePaint(border.paint, RectF(0f, 0f, w, h), opacity)) return
            val d = if (border.position == BorderPosition.INSIDE) half else -half
            shapeBox.inset(d, d)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = border.width
            if (circle) {
                canvas.drawOval(shapeBox, paint)
            } else {
                val radius = if (r > 0f) maxOf(0f, r - d) else 0f
                if (radius > 0f) canvas.drawRoundRect(shapeBox, radius, radius, paint) else canvas.drawRect(shapeBox, paint)
            }
            return
        }
        val path = maskPath(mask, w, h, corner, strokePath, sides, inner, square)
        val count = canvas.save()
        when (border.position) {
            BorderPosition.INSIDE -> canvas.clipPath(path)
            BorderPosition.OUTSIDE -> canvas.clipOutPath(path)
            BorderPosition.CENTER -> Unit
        }
        if (!configurePaint(border.paint, RectF(0f, 0f, w, h), opacity)) {
            canvas.restoreToCount(count)
            return
        }
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = if (border.position == BorderPosition.CENTER) border.width else border.width * 2f
        canvas.drawPath(path, paint)
        canvas.restoreToCount(count)
    }

    /**
     * A soft shadow: the outline filled with the shadow color, blurred once at roughly on-screen
     * resolution, cached, and drawn offset under the layer.
     */
    private fun drawShadow(
        canvas: Canvas, shadow: Shadow, mask: MaskShape, w: Float, h: Float, corner: Float, opacity: Float, scale: Float,
        sides: Int = 5, inner: Float = 0.45f, square: Boolean = false,
        /** Whose shadow (layer id): while resizing, its last shadow is stretched instead of recomputed every frame. */
        slot: String,
        /** How far a frame reaches past the outline (outside or centred borders): the shadow falls from it too. */
        grow: Float = 0f,
    ) {
        if (grow > 0f) {
            // The framed outline: grown on every side, corners rounder by the same.
            // Undone by translating back (no save/restore needed: the shadow changes nothing else).
            canvas.translate(-grow, -grow)
            drawShadow(canvas, shadow, mask, w + 2f * grow, h + 2f * grow, if (corner > 0f) corner + grow else 0f, opacity, scale, sides, inner, square, slot)
            canvas.translate(grow, grow)
            return
        }
        if (w <= 0f || h <= 0f) return
        // Work resolution: on-screen size, capped so huge layers stay cheap.
        val px = quantize((pixelScale * scale).coerceIn(0.05f, 1f).let { k -> minOf(k, MAX_SHADOW_PX / maxOf(w, h)) })
        val pad = shadow.blur * 2f
        val base = "sh:$mask:$sides:$inner:$square:${w.roundToInt()}:${h.roundToInt()}:${corner.roundToInt()}:${shadow.blur.roundToInt()}:${shadow.paint.hashCode()}"
        val blurred = effect("sh:$slot", "$base:$px") {
            val bw = maxOf(1, ((w + 2 * pad) * px).roundToInt())
            val bh = maxOf(1, ((h + 2 * pad) * px).roundToInt())
            val silhouette = android.graphics.Bitmap.createBitmap(bw, bh, android.graphics.Bitmap.Config.ARGB_8888)
            val c = Canvas(silhouette)
            c.scale(px, px)
            c.translate(pad, pad)
            // Solid or gradient: the gradient spans the shape's own box inside the silhouette.
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            configurePaint(shadow.paint, RectF(0f, 0f, w, h), 1f, p)
            c.drawPath(maskPath(mask, w, h, corner, Path(), sides, inner, square), p)
            Blur.blurred(silhouette, shadow.blur * px)
        }
            ?: return // not ready yet: appears as soon as it is computed
        paint.reset()
        paint.isFilterBitmap = true
        paint.alpha = (opacity * 255).roundToInt()
        bounds.set(-pad + shadow.offset.x, -pad + shadow.offset.y, w + pad + shadow.offset.x, h + pad + shadow.offset.y)
        canvas.drawBitmap(blurred.bitmap, null, bounds, paint)
    }

    /** The shadow of a photo without its background: its silhouette in the shadow's color, blurred once and cached. */
    private fun drawCutShadow(canvas: Canvas, node: ImageNode, shadow: Shadow, w: Float, h: Float, opacity: Float, scale: Float) {
        if (w <= 0f || h <= 0f) return
        val asset = project?.assets?.get(node.assetId) ?: return
        val px = quantize((pixelScale * scale).coerceIn(0.05f, 1f).let { k -> minOf(k, MAX_SHADOW_PX / maxOf(w, h)) })
        val picture = images?.bitmap(asset, (w * px / node.crop.width).toInt(), (h * px / node.crop.height).toInt()) ?: return
        val pad = shadow.blur * 2f
        val base = "csh:${node.assetId}:${node.crop}:${node.flipX}:${node.flipY}:${node.mask}:${node.maskSides}:${node.maskInner}:${node.maskSquare}:" +
            "${w.roundToInt()}:${h.roundToInt()}:${node.cornerRadius.roundToInt()}:${shadow.blur.roundToInt()}:${shadow.paint.hashCode()}"
        val blurred = effect("sh:${node.id}", "$base:$px") {
            val silhouette = android.graphics.Bitmap.createBitmap(
                maxOf(1, ((w + 2 * pad) * px).roundToInt()), maxOf(1, ((h + 2 * pad) * px).roundToInt()), android.graphics.Bitmap.Config.ARGB_8888,
            )
            val c = Canvas(silhouette)
            c.scale(px, px)
            c.translate(pad, pad)
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            configurePaint(shadow.paint, RectF(0f, 0f, w, h), 1f, p)
            c.drawPath(maskPath(node.mask, w, h, node.cornerRadius, Path(), node.maskSides, node.maskInner, node.maskSquare), p)
            // Only where the photo has something.
            if (node.flipX || node.flipY) c.scale(if (node.flipX) -1f else 1f, if (node.flipY) -1f else 1f, w / 2f, h / 2f)
            val keep = Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN) }
            val part = Rect(
                (node.crop.left * picture.width).roundToInt(), (node.crop.top * picture.height).roundToInt(),
                (node.crop.right * picture.width).roundToInt(), (node.crop.bottom * picture.height).roundToInt(),
            )
            c.drawBitmap(picture, part, RectF(0f, 0f, w, h), keep)
            Blur.blurred(silhouette, shadow.blur * px)
        } ?: return
        paint.reset()
        paint.isFilterBitmap = true
        paint.alpha = (opacity * 255).roundToInt()
        bounds.set(-pad + shadow.offset.x, -pad + shadow.offset.y, w + pad + shadow.offset.x, h + pad + shadow.offset.y)
        canvas.drawBitmap(blurred.bitmap, null, bounds, paint)
    }

    private fun filterFor(filter: com.insula.gramtools.core.model.PhotoFilter?, a: Adjustments): ColorMatrixColorFilter? {
        if (a.isNeutralColor && filter == null) return null
        if (colorFilters.size > 64) colorFilters.clear()
        return colorFilters.getOrPut(filter to a) { ColorMatrixColorFilter(colorMatrixFor(filter, a)) }
    }

    /** A photo filling the artboard: cover (crop to fill), contain (fit inside) or stretch. */
    private fun drawImageBackground(canvas: Canvas, fill: Fill.ImageFill, area: RectF) {
        val asset = project?.assets?.get(fill.assetId)
        val bitmap = asset?.let { images?.bitmap(it, (area.width() * pixelScale).toInt(), (area.height() * pixelScale).toInt()) }
        if (bitmap == null) {
            paint.reset()
            paint.color = PLACEHOLDER
            canvas.drawRect(area, paint)
            return
        }
        val bw = bitmap.width.toFloat()
        val bh = bitmap.height.toFloat()
        val dst = RectF(area)
        src.set(0, 0, bitmap.width, bitmap.height)
        when (fill.fit) {
            ImageFit.COVER -> {
                val k = maxOf(area.width() / bw, area.height() / bh)
                val sw = area.width() / k
                val sh = area.height() / k
                src.set(((bw - sw) / 2f).roundToInt(), ((bh - sh) / 2f).roundToInt(), ((bw + sw) / 2f).roundToInt(), ((bh + sh) / 2f).roundToInt())
            }
            ImageFit.CONTAIN -> {
                val k = minOf(area.width() / bw, area.height() / bh)
                val dw = bw * k
                val dh = bh * k
                dst.set(area.centerX() - dw / 2f, area.centerY() - dh / 2f, area.centerX() + dw / 2f, area.centerY() + dh / 2f)
            }
            ImageFit.STRETCH -> Unit
        }
        // Background blur is in artboard pixels, converted to this bitmap's pixels.
        val (drawn, _) = blurredOrSelf(
            bitmap,
            fill.blurRadius * (src.width().toFloat() / maxOf(1f, if (fill.fit == ImageFit.CONTAIN) dst.width() else area.width())),
            "bg:${fill.assetId}:${fill.blurRadius.roundToInt()}",
        )
        // Map the source rectangle onto whatever size the (possibly reused) blurred copy has.
        if (drawn !== bitmap) {
            val kx = drawn.width.toFloat() / bitmap.width
            val ky = drawn.height.toFloat() / bitmap.height
            src.set((src.left * kx).roundToInt(), (src.top * ky).roundToInt(), (src.right * kx).roundToInt(), (src.bottom * ky).roundToInt())
        }
        paint.reset()
        paint.isFilterBitmap = true
        canvas.drawBitmap(drawn, src, dst, paint)
    }

    private fun drawShape(canvas: Canvas, node: ShapeNode, opacity: Float, scale: Float) {
        if (node.shape == ShapeType.ARROW) {
            drawArrow(canvas, node, opacity)
            return
        }
        val outlineMask = if (node.shape == ShapeType.ELLIPSE) MaskShape.ELLIPSE else MaskShape.RECT
        val trim = shapeTrim
        shapeTrim = null
        if (trim != null) {
            traceShape(canvas, node, opacity, trim, scale, outlineMask)
            return
        }
        node.shadow?.let { drawShadow(canvas, it, outlineMask, node.size.width, node.size.height, node.cornerRadius, opacity, scale, slot = node.id, grow = node.border.reach()) }
        drawShapeFill(canvas, node, opacity)
        node.border?.let { drawBorder(canvas, it, outlineMask, node.size.width, node.size.height, node.cornerRadius, opacity) }
    }

    private val tracePath = Path()
    private val traceSeg = Path()

    /**
     * Trace: the outline is drawn around the shape (in its border's paint, or its fill's when it has
     * none) over the first 70%, then the fill and shadow fade in.
     */
    private fun traceShape(canvas: Canvas, node: ShapeNode, opacity: Float, trim: Float, scale: Float, outlineMask: MaskShape) {
        val w = node.size.width
        val h = node.size.height
        val fillIn = ((trim - 0.6f) / 0.4f).coerceIn(0f, 1f)
        if (fillIn > 0f) {
            node.shadow?.let { drawShadow(canvas, it, outlineMask, w, h, node.cornerRadius, opacity * fillIn, scale, slot = node.id, grow = node.border.reach()) }
            drawShapeFill(canvas, node, opacity * fillIn)
        }
        val border = node.border
        val lineWidth = border?.width ?: (minOf(w, h) * 0.02f + 2f * motionUnit)
        tracePath.reset()
        val inset = if (border == null) lineWidth / 2f else 0f
        val box = RectF(inset, inset, w - inset, h - inset)
        if (node.shape == ShapeType.ELLIPSE) tracePath.addOval(box, Path.Direction.CW)
        else if (node.cornerRadius > 0f) tracePath.addRoundRect(box, node.cornerRadius, node.cornerRadius, Path.Direction.CW)
        else tracePath.addRect(box, Path.Direction.CW)
        arrowMeasure.setPath(tracePath, true)
        val len = arrowMeasure.length
        traceSeg.reset()
        arrowMeasure.getSegment(0f, len * (trim / 0.7f).coerceIn(0f, 1f), traceSeg, true)
        bounds.set(0f, 0f, w, h)
        if (!configurePaint(border?.paint ?: node.fill, bounds, opacity)) return
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = lineWidth
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        canvas.drawPath(traceSeg, paint)
        paint.style = Paint.Style.FILL
    }

    private fun drawShapeFill(canvas: Canvas, node: ShapeNode, opacity: Float) {
        bounds.set(0f, 0f, node.size.width, node.size.height)
        if (!configurePaint(node.fill, bounds, opacity)) return
        when (node.shape) {
            ShapeType.RECT ->
                if (node.cornerRadius > 0f) {
                    canvas.drawRoundRect(bounds, node.cornerRadius, node.cornerRadius, paint)
                } else {
                    canvas.drawRect(bounds, paint)
                }
            ShapeType.ELLIPSE -> canvas.drawOval(bounds, paint)
            ShapeType.ARROW -> Unit // drawn by drawArrow
        }
    }

    /**
     * An arrow across its box, left to right: a straight or curved (quadratic) line, solid, dashed
     * or dotted, with a head at each end pointing along the line. Painted with the shape's fill.
     */
    private val arrowLine = Path()
    private val arrowSeg = Path()
    private val arrowMeasure = android.graphics.PathMeasure()
    private val arrowPos = FloatArray(2)
    private val arrowPos2 = FloatArray(2)
    private val headPaint = Paint()
    private val headPath = Path()
    private val headBox = RectF()

    private fun drawArrow(canvas: Canvas, node: ShapeNode, opacity: Float) {
        // Drawn on: the line runs from its start to [trim] of its length, the end head at the tip.
        val trim = shapeTrim
        shapeTrim = null
        val march = dashPhase
        dashPhase = 0f
        val a = node.arrow ?: com.insula.gramtools.core.model.ArrowStyle()
        val w = node.size.width
        val h = node.size.height
        val t = a.thickness.coerceAtLeast(0.5f)
        // The centerline: a straight or bent line across the box, or the drawn path.
        arrowLine.reset()
        if (a.usesPath || a.curve == 0f) {
            val pts = com.insula.gramtools.core.model.ArrowGeometry.points(a).map { com.insula.gramtools.core.model.Vec2(it.x * w, it.y * h) }
            val pieces = com.insula.gramtools.core.model.ArrowGeometry.smoothPath(pts, if (a.usesPath) a.smoothness else 0f)
            arrowLine.moveTo(pts[0].x, pts[0].y)
            for (c in pieces) {
                if (c.c1 == c.from && c.c2 == c.to) arrowLine.lineTo(c.to.x, c.to.y)
                else arrowLine.cubicTo(c.c1.x, c.c1.y, c.c2.x, c.c2.y, c.to.x, c.to.y)
            }
        } else {
            arrowLine.moveTo(0f, h / 2f)
            arrowLine.quadTo(w / 2f, h / 2f - a.curve * h, w, h / 2f)
        }
        arrowMeasure.setPath(arrowLine, false)
        val len = arrowMeasure.length
        if (len <= 0f) return
        bounds.set(0f, 0f, w, h)
        if (!configurePaint(node.fill, bounds, opacity)) return
        val fillPaint = Paint(paint)
        // Each head points the way the line arrives: from a point one head-length back to the end.
        val tip = len * (trim ?: 1f).coerceIn(0f, 1f)
        fun headAt(head: com.insula.gramtools.core.model.HeadStyle, atEnd: Boolean): Triple<Float, Float, Float> {
            val back = (t * head.size).coerceAtMost(len / 2f).coerceAtLeast(0.01f)
            arrowMeasure.getPosTan(if (atEnd) tip else 0f, arrowPos, null)
            arrowMeasure.getPosTan(if (atEnd) (tip - back).coerceAtLeast(0f) else back, arrowPos2, null)
            val angle = kotlin.math.atan2(arrowPos[1] - arrowPos2[1], arrowPos[0] - arrowPos2[0])
            return Triple(arrowPos[0], arrowPos[1], angle)
        }
        val startHead = headAt(a.start, atEnd = false)
        val endHead = headAt(a.end, atEnd = true)
        // The line stops where each head's body begins, so it never pokes through.
        val s0 = headInset(a.start, t)
        val s1 = headInset(a.end, t)
        arrowSeg.reset()
        // While drawing on, the head grows in as the tip passes its own length.
        val headIn = if (trim == null) 1f else ((tip - t * a.end.size) / (t * a.end.size)).coerceIn(0f, 1f)
        val lineEnd = if (trim == null) len - s1 else (tip - s1 * headIn).coerceAtMost(len - s1)
        if (lineEnd > s0) arrowMeasure.getSegment(s0, lineEnd, arrowSeg, true)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = t
        paint.strokeCap = if (a.roundEnds || a.line == com.insula.gramtools.core.model.LineStyle.DOTTED) Paint.Cap.ROUND else Paint.Cap.BUTT
        paint.strokeJoin = Paint.Join.ROUND
        paint.pathEffect = when (a.line) {
            com.insula.gramtools.core.model.LineStyle.SOLID -> null
            com.insula.gramtools.core.model.LineStyle.DASHED ->
                (t * a.dash.coerceAtLeast(0.2f)).let { d -> (t * a.gap.coerceAtLeast(0.2f)).let { g -> android.graphics.DashPathEffect(floatArrayOf(d, g), -march * (d + g)) } }
            com.insula.gramtools.core.model.LineStyle.DOTTED ->
                (t * (a.gap.coerceAtLeast(0.2f) + 0.5f)).let { g -> android.graphics.DashPathEffect(floatArrayOf(0.01f, g), -march * (g + 0.01f)) }
        }
        canvas.drawPath(arrowSeg, paint)
        paint.pathEffect = null
        if (trim == null || tip > 0f) drawArrowHead(canvas, a.start, startHead, t, fillPaint, a.roundEnds, opacity)
        if (headIn > 0f) {
            // The end head grows in at the tip.
            val c = canvas.save()
            if (headIn < 1f) canvas.scale(headIn, headIn, endHead.first, endHead.second)
            drawArrowHead(canvas, a.end, endHead, t, fillPaint, a.roundEnds, opacity)
            canvas.restoreToCount(c)
        }
    }

    /** How far before the tip the line stops for [head]. */
    private fun headInset(head: com.insula.gramtools.core.model.HeadStyle, t: Float): Float {
        val s = t * head.size
        return when (head.shape) {
            com.insula.gramtools.core.model.ArrowHead.NONE, com.insula.gramtools.core.model.ArrowHead.OPEN,
            com.insula.gramtools.core.model.ArrowHead.BAR -> 0f
            com.insula.gramtools.core.model.ArrowHead.TRIANGLE -> if (head.hollow) s else s * 0.8f
            com.insula.gramtools.core.model.ArrowHead.STEALTH -> if (head.hollow) s * 0.7f else s * 0.6f
            com.insula.gramtools.core.model.ArrowHead.DIAMOND -> if (head.hollow) s else s * 0.5f
            else -> if (head.hollow) s * 0.8f else s * 0.4f
        }
    }

    /** One arrow head, a small shape of its own, with its tip at the line's end, turned along it. */
    private fun drawArrowHead(
        canvas: Canvas, head: com.insula.gramtools.core.model.HeadStyle, at: Triple<Float, Float, Float>,
        thickness: Float, lineFill: Paint, round: Boolean, opacity: Float,
    ) {
        val type = head.shape
        if (type == com.insula.gramtools.core.model.ArrowHead.NONE) return
        val size = thickness * head.size.coerceAtLeast(0.5f)
        val wide = head.width.coerceIn(0.2f, 3f)
        val hh = size * 0.55f * wide // half height of pointed heads
        val r = size * 0.4f // half size of round/square heads
        val count = canvas.save()
        canvas.translate(at.first, at.second)
        canvas.rotate(Math.toDegrees(at.third.toDouble()).toFloat() + head.angle)
        val p = headPaint
        val fill = head.fill
        if (fill != null) {
            headBox.set(-size, -maxOf(hh, r * wide), 0f, maxOf(hh, r * wide))
            if (!configurePaint(fill, headBox, opacity, p)) { canvas.restoreToCount(count); return }
        } else {
            p.set(lineFill)
        }
        p.isAntiAlias = true
        val outline = head.hollow || type == com.insula.gramtools.core.model.ArrowHead.OPEN
        if (outline) {
            p.style = Paint.Style.STROKE
            p.strokeWidth = if (type == com.insula.gramtools.core.model.ArrowHead.OPEN) thickness else maxOf(1f, thickness * 0.6f)
            p.strokeCap = if (round) Paint.Cap.ROUND else Paint.Cap.BUTT
            p.strokeJoin = if (round) Paint.Join.ROUND else Paint.Join.MITER
        } else {
            p.style = Paint.Style.FILL
        }
        // Hollow shapes are drawn half a stroke inside so their outside edge matches the filled one.
        val pad = if (outline && type != com.insula.gramtools.core.model.ArrowHead.OPEN) p.strokeWidth / 2f else 0f
        val path = headPath
        path.reset()
        when (type) {
            com.insula.gramtools.core.model.ArrowHead.TRIANGLE -> {
                path.moveTo(-pad, 0f); path.lineTo(-size + pad, -hh + pad); path.lineTo(-size + pad, hh - pad); path.close()
            }
            com.insula.gramtools.core.model.ArrowHead.STEALTH -> {
                path.moveTo(-pad, 0f); path.lineTo(-size + pad, -hh + pad); path.lineTo(-size * 0.7f, 0f); path.lineTo(-size + pad, hh - pad); path.close()
            }
            com.insula.gramtools.core.model.ArrowHead.OPEN -> {
                path.moveTo(-size, -hh); path.lineTo(0f, 0f); path.lineTo(-size, hh)
            }
            com.insula.gramtools.core.model.ArrowHead.CIRCLE ->
                path.addOval(RectF(-2 * r + pad, -r * wide + pad, -pad, r * wide - pad), Path.Direction.CW)
            com.insula.gramtools.core.model.ArrowHead.SQUARE ->
                path.addRect(RectF(-2 * r + pad, -r * wide + pad, -pad, r * wide - pad), Path.Direction.CW)
            com.insula.gramtools.core.model.ArrowHead.DIAMOND -> {
                val dh = r * wide
                path.moveTo(-pad, 0f); path.lineTo(-size * 0.5f, -dh + pad); path.lineTo(-size + pad, 0f); path.lineTo(-size * 0.5f, dh - pad); path.close()
            }
            com.insula.gramtools.core.model.ArrowHead.BAR ->
                path.addRect(RectF(-thickness / 2f, -hh, thickness / 2f, hh), Path.Direction.CW)
            com.insula.gramtools.core.model.ArrowHead.STAR, com.insula.gramtools.core.model.ArrowHead.HEART -> {
                // The same outlines as the photo masks, centered one radius back from the tip.
                val bw = 2 * r - 2 * pad
                val bh = 2 * r * wide - 2 * pad
                val m = if (type == com.insula.gramtools.core.model.ArrowHead.STAR) MaskShape.STAR else MaskShape.HEART
                maskPath(m, bw, bh, 0f, path, sides = 5, inner = 0.45f)
                val turn = android.graphics.Matrix()
                turn.setTranslate(-bw / 2f, -bh / 2f)
                // Turned a quarter: the star's top point leads, the heart's point faces back along the line.
                turn.postRotate(90f)
                turn.postTranslate(-r, 0f)
                path.transform(turn)
            }
            com.insula.gramtools.core.model.ArrowHead.NONE -> Unit
        }
        canvas.drawPath(path, p)
        canvas.restoreToCount(count)
    }

    /** Sets up [paint] to paint [fill] over [area]. Returns false if there is nothing to draw. */
    private fun configurePaint(fill: Fill, area: RectF, opacity: Float, target: Paint = paint): Boolean {
        target.reset()
        target.isAntiAlias = true
        target.style = Paint.Style.FILL
        when (fill) {
            is Fill.Solid -> {
                target.color = fill.color.argb
                target.alpha = (android.graphics.Color.alpha(fill.color.argb) * opacity).roundToInt()
                return true
            }
            is Fill.LinearGradient -> {
                val st = fill.start
                val en = fill.end
                if (st != null && en != null) {
                    // Explicit ends (may lie outside the area); reflected mirrors from the start point.
                    val x0 = area.left + st.x * area.width()
                    val y0 = area.top + st.y * area.height()
                    val x1 = area.left + en.x * area.width()
                    val y1 = area.top + en.y * area.height()
                    if (x0 != x1 || y0 != y1) {
                        target.shader = LinearGradient(
                            x0, y0, x1, y1,
                            fill.stops.map { it.color.argb }.toIntArray(),
                            fill.stops.map { it.offset }.toFloatArray(),
                            if (fill.reflect) Shader.TileMode.MIRROR else Shader.TileMode.CLAMP,
                        )
                        target.alpha = (opacity * 255).roundToInt()
                        return true
                    }
                }
                val rad = Math.toRadians(fill.angleDegrees.toDouble())
                val dx = cos(rad).toFloat()
                val dy = sin(rad).toFloat()
                // Half-length so the gradient spans the area's full extent along its direction.
                val half = abs(area.width() / 2f * dx) + abs(area.height() / 2f * dy)
                val cx = area.centerX()
                val cy = area.centerY()
                target.shader = if (fill.reflect) {
                    // Reflected: the gradient runs from the middle to each edge, mirrored.
                    LinearGradient(
                        cx, cy, cx + dx * half, cy + dy * half,
                        fill.stops.map { it.color.argb }.toIntArray(),
                        fill.stops.map { it.offset }.toFloatArray(),
                        Shader.TileMode.MIRROR,
                    )
                } else {
                    LinearGradient(
                        cx - dx * half, cy - dy * half, cx + dx * half, cy + dy * half,
                        fill.stops.map { it.color.argb }.toIntArray(),
                        fill.stops.map { it.offset }.toFloatArray(),
                        Shader.TileMode.CLAMP,
                    )
                }
            }
            is Fill.RadialGradient -> {
                target.shader = RadialGradient(
                    area.left + fill.center.x * area.width(),
                    area.top + fill.center.y * area.height(),
                    fill.radius * max(area.width(), area.height()),
                    fill.stops.map { it.color.argb }.toIntArray(),
                    fill.stops.map { it.offset }.toFloatArray(),
                    Shader.TileMode.CLAMP,
                )
            }
            is Fill.SweepGradient -> {
                val cx = area.left + fill.center.x * area.width()
                val cy = area.top + fill.center.y * area.height()
                target.shader = android.graphics.SweepGradient(
                    cx, cy,
                    fill.stops.map { it.color.argb }.toIntArray(),
                    fill.stops.map { it.offset }.toFloatArray(),
                ).apply { setLocalMatrix(android.graphics.Matrix().apply { setRotate(fill.angleDegrees, cx, cy) }) }
            }
            is Fill.ImageFill -> return false // Image fills are rendered from Phase 2.
        }
        target.alpha = (opacity * 255).roundToInt()
        return true
    }

    private companion object {
        /** Neutral gray shown while a photo loads or if it's missing. */
        const val PLACEHOLDER = 0xFFD9DADF.toInt()
        /** The photo symbol on an empty photo spot. */
        const val PLACEHOLDER_SYMBOL = 0xFF9A9AA5.toInt()
        /** How strongly sample (placeholder) text shows. */
        const val PLACEHOLDER_TEXT_ALPHA = 0.7f
        const val BLUR_COPIES = 6
        const val EFFECT_CACHE_KB = 24 * 1024
        /** Longest side of a shadow silhouette, in pixels. */
        const val MAX_SHADOW_PX = 512f

        /**
         * For a rectangle (any corners) or oval [mask]: puts the shape's box in [box] and returns the
         * corner radius (0 for an oval or a square-cornered rectangle); null for other shapes.
         */
        fun simpleShape(mask: MaskShape, w: Float, h: Float, corner: Float, square: Boolean, box: RectF): Float? {
            if (mask != MaskShape.RECT && mask != MaskShape.ELLIPSE) return null
            if (square && w != h) {
                val side = minOf(w, h)
                box.set((w - side) / 2f, (h - side) / 2f, (w + side) / 2f, (h + side) / 2f)
            } else {
                box.set(0f, 0f, w, h)
            }
            return if (mask == MaskShape.RECT) minOf(corner.coerceAtLeast(0f), minOf(box.width(), box.height()) / 2f) else 0f
        }

        /** Rounds a resolution factor up to a power of two, so effects are rebuilt only at 2× zoom steps. */
        fun quantize(px: Float): Float {
            var q = 1f
            while (q / 2f >= px && q > 1f / 64f) q /= 2f
            return q
        }
    }
}

/** The single background thread that computes blurs and shadows for the editor. */
private val SharedEffectWorker: java.util.concurrent.ExecutorService by lazy {
    java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "gramtools-effects").apply { isDaemon = true } }
}
