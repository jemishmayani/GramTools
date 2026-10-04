package com.insula.gramtools.core.storage

import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.PixelSize
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ProjectKind
import com.insula.gramtools.core.model.Slide

fun testProject(id: String = "p1", name: String = "Test", color: Int = Color.White.argb) = Project(
    id = id, name = name, createdAt = 1, updatedAt = 1,
    kind = ProjectKind.CAROUSEL,
    slideSize = PixelSize(1080, 1350),
    slides = listOf(Slide("s1"), Slide("s2")),
    background = Fill.Solid(Color(color)),
)
