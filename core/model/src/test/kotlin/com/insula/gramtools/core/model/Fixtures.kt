package com.insula.gramtools.core.model

/** A project that uses every Phase 0 model type, for round-trip tests. */
fun fullFixtureProject(): Project {
    val red = Color.fromHex("#FFE53935")
    val blue = Color.fromHex("#FF1E88E5")
    return Project(
        id = "project-1",
        name = "Fixture",
        createdAt = 1_700_000_000_000,
        updatedAt = 1_700_000_100_000,
        kind = ProjectKind.CAROUSEL,
        slideSize = PixelSize(1080, 1350),
        slides = listOf(Slide("s1"), Slide("s2", background = Fill.Solid(Color.fromHex("#FF101820"))), Slide("s3")),
        background = Fill.LinearGradient(
            stops = listOf(GradientStop(0f, red), GradientStop(1f, blue)),
            angleDegrees = 45f,
        ),
        layers = listOf(
            ShapeNode(
                id = "rect-1",
                size = Size(1500f, 400f), // crosses the slide 1/2 boundary
                transform = Transform(position = Animatable(Vec2(1080f, 675f))),
                fill = Fill.Solid(Color.fromHex("#80FFFFFF")),
                cornerRadius = 24f,
                pin = Pin(PinEdge.START, PinEdge.END),
                border = Border(2f, Color.Black),
                animation = LayerAnimation(
                    enter = Motion("rise", durationMs = 700, delayMs = 100, easing = Easing.BACK_OUT, direction = MotionDirection.UP, strength = 1.5f),
                    exit = Motion("fade", durationMs = 400),
                    loop = Motion("float", durationMs = 2000, easing = Easing.LINEAR, strength = 0.5f),
                    startMs = 200,
                    endMs = 900,
                    loopOffsetMs = 350,
                ),
            ),
            GroupNode(
                id = "group-1",
                locked = true,
                size = Size(300f, 300f),
                transform = Transform(
                    position = Animatable(
                        Vec2(500f, 500f),
                        listOf(
                            Keyframe(0, Vec2(500f, 500f), Easing.EASE_OUT),
                            Keyframe(600, Vec2(700f, 500f), Easing.SPRING),
                            Keyframe(1000, Vec2(800f, 500f)),
                        ),
                    ),
                    rotation = Animatable(15f),
                    scale = Animatable(Vec2(2f, 2f)),
                    pivot = Vec2(0f, 0f),
                ),
                opacity = Animatable(1f, listOf(Keyframe(0, 0f), Keyframe(500, 1f, Easing.EASE_IN_OUT))),
                children = listOf(
                    ShapeNode(
                        id = "ellipse-1",
                        hidden = true,
                        shape = ShapeType.ELLIPSE,
                        size = Size(100f, 100f),
                        transform = Transform(position = Animatable(Vec2(50f, 50f))),
                        fill = Fill.RadialGradient(
                            stops = listOf(GradientStop(0f, Color.White), GradientStop(1f, Color.Transparent)),
                            center = Vec2(0.3f, 0.3f),
                            radius = 0.8f,
                        ),
                    ),
                ),
            ),
            ImageNode(
                id = "photo-1", cutFrom = "whole-1",
                size = Size(800f, 1000f),
                transform = Transform(position = Animatable(Vec2(2700f, 675f)), rotation = Animatable(-5f)),
                assetId = "a1",
                crop = ImageCrop(0.25f, 0f, 0.75f, 1f),
                flipX = true,
                mask = MaskShape.ARCH,
                adjust = Adjustments(brightness = 0.25f, contrast = -0.5f, saturation = 0.5f, warmth = 0.25f),
                filter = PhotoFilter("film", 0.75f),
                blur = BlurEffect(amount = 8f),
                border = Border(6f, Color.White),
                shadow = Shadow(Color.fromHex("#80000000"), blur = 24f, offset = Vec2(0f, 12f)),
            ),
            TextNode(
                id = "text-1",
                size = Size(900f, 180f),
                transform = Transform(position = Animatable(Vec2(540f, 1100f))),
                text = "Hello\nworld",
                style = TypeStyle(
                    font = FontRef(family = "montserrat", weight = 800),
                    size = 72f,
                    fill = Fill.LinearGradient(listOf(GradientStop(0f, red), GradientStop(1f, blue)), 0f),
                    align = TextAlign.START,
                    lineHeight = 1.1f,
                    letterSpacing = 0.05f,
                    stroke = Border(4f, Color.White, BorderPosition.OUTSIDE),
                    shadow = Shadow(Color.fromHex("#66000000"), blur = 12f, offset = Vec2(0f, 6f)),
                    background = TextBackground(Color.fromHex("#FF111111")),
                    highlight = TextHighlight(Color.fromHex("#FFFACC15"), padding = 4f),
                    curve = 0.25f,
                ),
                animation = LayerAnimation(enter = Motion("typewriter", durationMs = 1200, by = TextSplit.LETTER, stagger = 0.2f)),
            ),
            CollageNode(
                id = "collage-1",
                size = Size(1000f, 1000f),
                transform = Transform(position = Animatable(Vec2(1620f, 675f))),
                layout = CollageLayout("side-by-side", columns = listOf(0.5f), areas = listOf(CellArea(0, 0, 1, 1), CellArea(1, 0, 2, 1))),
                gap = 20f,
                margin = 10f,
                cornerRadius = 16f,
                background = Fill.Solid(Color.White),
                cells = listOf(
                    ImageNode(id = "cell-1", size = Size(480f, 980f), transform = Transform(position = Animatable(Vec2(250f, 500f))), assetId = "a1", crop = ImageCrop(0.3f, 0f, 0.7f, 1f)),
                    ImageNode(id = "cell-2", size = Size(480f, 980f), transform = Transform(position = Animatable(Vec2(750f, 500f))), assetId = "", placeholder = true),
                ),
            ),
            ImageNode(
                id = "video-1",
                size = Size(1080f, 1350f),
                transform = Transform(position = Animatable(Vec2(2700f, 675f))),
                assetId = "v1",
                crop = ImageCrop(0f, 0.1f, 1f, 0.9f),
                video = VideoClip(trimStartMs = 1000, trimEndMs = 9000, speed = 1.5f, volume = 0.6f, loop = true, fadeInMs = 300, fadeOutMs = 700),
                transition = Transition(TransitionKind.PUSH, 600, MotionDirection.LEFT),
            ),
        ),
        assets = mapOf(
            "a1" to Asset("a1", AssetType.IMAGE, "abc.jpg", "abc123", 4000, 3000),
            "v1" to Asset("v1", AssetType.VIDEO, "clip.mp4", "def456", 1080, 1920, durationMs = 12_500, hasAudio = true),
            "m1" to Asset("m1", AssetType.AUDIO, "song.m4a", "aac789", durationMs = 180_000),
            "r1" to Asset("r1", AssetType.AUDIO, "voice.m4a", "rec1", durationMs = 4000, hasAudio = true),
        ),
        audio = listOf(AudioTrack("track-1", "m1", startMs = 0, trimStartMs = 30_000, trimEndMs = 60_000, volume = 0.8f, fadeInMs = 500, fadeOutMs = 1500, muted = true, beats = listOf(30_250, 30_750))),
        coverMs = 400,
        resizedFrom = "project-0",
        caption = "Three ways to sleep better\n#sleep #health",
        voice = listOf(AudioTrack("voice-1", "r1", startMs = 200, duckUnderClips = false)),
        subtitles = Subtitles(
            lines = listOf(SubtitleLine("line-1", "Three ways to sleep better", 0, 900), SubtitleLine("line-2", "Keep the same hours", 900, 1000)),
            style = TypeStyle(font = FontRef(family = "inter", weight = 700, role = FontRole.HEADING), size = 66f, fill = Fill.Solid(Color.Black), background = TextBackground(red, padding = 20f)),
            place = 0.7f, hidden = true,
        ),
        folder = "Sleep",
        timeline = Timeline(durationMs = 1000, fps = 30),
    )
}

/** The smallest valid project. */
fun minimalProject(): Project = Project(
    id = "p",
    name = "Minimal",
    createdAt = 0,
    updatedAt = 0,
    kind = ProjectKind.POST,
    slideSize = PixelSize(1080, 1080),
    slides = listOf(Slide("s1")),
    background = Fill.Solid(Color.White),
)
