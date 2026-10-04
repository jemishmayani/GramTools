package com.insula.gramtools.core.model

/** Single-slide Instagram formats. */
enum class CanvasFormat(val label: String, val kind: ProjectKind, val size: PixelSize) {
    SQUARE("1:1", ProjectKind.POST, PixelSize(1080, 1080)),
    PORTRAIT("4:5", ProjectKind.POST, PixelSize(1080, 1350)),
    PORTRAIT_3_4("3:4", ProjectKind.POST, PixelSize(1080, 1440)),
    LANDSCAPE("1.91:1", ProjectKind.POST, PixelSize(1080, 566)),
    STORY("Story", ProjectKind.STORY, PixelSize(1080, 1920)),
    REEL("Reel", ProjectKind.REEL, PixelSize(1080, 1920)),
}

/** Slide sizes offered for carousels. */
enum class CarouselAspect(val label: String, val size: PixelSize) {
    SQUARE("1:1", PixelSize(1080, 1080)),
    PORTRAIT("4:5", PixelSize(1080, 1350)),
    PORTRAIT_3_4("3:4", PixelSize(1080, 1440)),
    TALL("9:16", PixelSize(1080, 1920)),
}

object NewProjects {
    const val MIN_CUSTOM_PX = 320
    const val MAX_CUSTOM_PX = 4096
    const val MIN_SLIDES = 2
    const val MAX_SLIDES = 20

    fun format(format: CanvasFormat, nowMs: Long, name: String = format.defaultName()) =
        create(name, format.kind, format.size, slideCount = 1, nowMs = nowMs)

    fun carousel(aspect: CarouselAspect, slideCount: Int, nowMs: Long, name: String = "Carousel ${aspect.label}"): Project {
        require(slideCount in MIN_SLIDES..MAX_SLIDES) { "Carousels have $MIN_SLIDES to $MAX_SLIDES slides" }
        return create(name, ProjectKind.CAROUSEL, aspect.size, slideCount, nowMs)
    }

    fun custom(width: Int, height: Int, nowMs: Long, name: String = "Custom ${width}×$height"): Project {
        require(width in MIN_CUSTOM_PX..MAX_CUSTOM_PX && height in MIN_CUSTOM_PX..MAX_CUSTOM_PX) {
            "Custom sizes are $MIN_CUSTOM_PX to $MAX_CUSTOM_PX px per side"
        }
        return create(name, ProjectKind.POST, PixelSize(width, height), slideCount = 1, nowMs = nowMs)
    }

    private fun create(name: String, kind: ProjectKind, size: PixelSize, slideCount: Int, nowMs: Long) = Project(
        id = newId(),
        name = name,
        createdAt = nowMs,
        updatedAt = nowMs,
        kind = kind,
        slideSize = size,
        slides = List(slideCount) { Slide(newId()) },
        background = Fill.Solid(Color.White),
    )

    private fun CanvasFormat.defaultName() = when (kind) {
        ProjectKind.POST -> "Post $label"
        else -> label
    }
}
