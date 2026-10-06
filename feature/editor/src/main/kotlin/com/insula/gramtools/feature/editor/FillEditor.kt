package com.insula.gramtools.feature.editor

import com.insula.gramtools.core.model.Fill

/** Paint helpers: a solid pick stores the plain color, a gradient goes in the optional fill. */
fun com.insula.gramtools.core.model.Border.withPaint(f: Fill) =
    if (f is Fill.Solid) copy(color = f.color, fill = null) else copy(fill = f)

fun com.insula.gramtools.core.model.TextBackground.withPaint(f: Fill) =
    if (f is Fill.Solid) copy(color = f.color, fill = null) else copy(fill = f)

fun com.insula.gramtools.core.model.TextHighlight.withPaint(f: Fill) =
    if (f is Fill.Solid) copy(color = f.color, fill = null) else copy(fill = f)

fun com.insula.gramtools.core.model.Shadow.withPaint(f: Fill) =
    if (f is Fill.Solid) copy(color = f.color, fill = null) else copy(fill = f)
