package com.insula.gramtools.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.GradientStop
import com.insula.gramtools.core.model.Vec2
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.Color as UiColor

/** The kinds of paint offered wherever a color is picked. */
enum class FillKind(val label: String) {
    SOLID("Solid"), LINEAR("Linear"), REFLECTED("Reflected"), RADIAL("Radial"), ANGULAR("Angular"),
}

fun Fill.kind(): FillKind = when (this) {
    is Fill.LinearGradient -> if (reflect) FillKind.REFLECTED else FillKind.LINEAR
    is Fill.RadialGradient -> FillKind.RADIAL
    is Fill.SweepGradient -> FillKind.ANGULAR
    else -> FillKind.SOLID
}

private fun Fill.stops(): List<GradientStop> = when (this) {
    is Fill.LinearGradient -> stops
    is Fill.RadialGradient -> stops
    is Fill.SweepGradient -> stops
    is Fill.Solid -> listOf(GradientStop(0f, color), GradientStop(1f, if (color == Color.White) Color.fromHex("#FF2F6BFF") else Color.White))
    else -> listOf(GradientStop(0f, Color.White), GradientStop(1f, Color.Black))
}

/** Builds a fill of [kind] from [stops], keeping the other settings of [from] where they apply. */
private fun build(kind: FillKind, stops: List<GradientStop>, from: Fill): Fill {
    val angle = when (from) {
        is Fill.LinearGradient -> from.angleDegrees
        is Fill.SweepGradient -> from.angleDegrees
        else -> 90f
    }
    return when (kind) {
        FillKind.SOLID -> Fill.Solid(stops.first().color)
        FillKind.LINEAR -> Fill.LinearGradient(stops, angle, reflect = false)
        FillKind.REFLECTED -> Fill.LinearGradient(stops, angle, reflect = true)
        FillKind.RADIAL -> Fill.RadialGradient(stops, (from as? Fill.RadialGradient)?.center ?: Vec2.Center, (from as? Fill.RadialGradient)?.radius ?: 0.6f)
        FillKind.ANGULAR -> Fill.SweepGradient(stops, (from as? Fill.SweepGradient)?.center ?: Vec2.Center, angle)
    }
}

private fun Fill.withStops(stops: List<GradientStop>): Fill = when (this) {
    is Fill.LinearGradient -> copy(stops = stops)
    is Fill.RadialGradient -> copy(stops = stops)
    is Fill.SweepGradient -> copy(stops = stops)
    else -> Fill.Solid(stops.first().color)
}

/**
 * Solid color or gradient (linear, reflected, radial, angular) with any number of color stops.
 * [onDrag] fires during slider and color drags (one undo step, ended by [onDragEnd]); [onSet]
 * applies a complete change (taps, swatches, hex).
 */
@Composable
fun FillEditor(fill: Fill, onDrag: (Fill) -> Unit, onDragEnd: () -> Unit, onSet: (Fill) -> Unit, startExpanded: Boolean = false) {
    // Compact by default: one row of quick picks; the arrow opens the full editor only when needed.
    var expanded by rememberSaveable { mutableStateOf(startExpanded) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        QuickColorRow(fill, expanded, onToggle = { expanded = !expanded }, onSet = onSet)
        Unfold(expanded) {
            FullFillEditor(fill, onDrag, onDragEnd, onSet)
        }
    }
}

/** One color to pick; see-through suggestions (e.g. shadows) keep their transparency. */
@Composable
private fun SwatchDot(c: Int, onSet: (Fill) -> Unit) {
    Box(
        Modifier.size(28.dp).clip(androidx.compose.foundation.shape.CircleShape).background(UiColor(c))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, androidx.compose.foundation.shape.CircleShape)
            .clickable { onSet(Fill.Solid(Color(if (c ushr 24 == 0) c or 0xFF000000.toInt() else c))) }
            .swatchSemantics(c),
    )
}

/**
 * The current color, then quick picks: suggestions for this tool and spot, the Brand Kit's colors
 * when one is on, a few basics and gradients. The arrow at the end opens the full editor.
 */
@Composable
private fun QuickColorRow(fill: Fill, expanded: Boolean, onToggle: () -> Unit, onSet: (Fill) -> Unit) {
    val brand = LocalBrandSwatches.current
    val design = LocalColorSuggestions.current
    val common = listOf(0xFFFFFFFF, 0xFF141418, 0xFF6B7280).map { it.toInt() }
    val turn by androidx.compose.animation.core.animateFloatAsState(if (expanded) 180f else 0f, Motion.medium(), label = "arrow")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(width = 40.dp, height = 32.dp).clip(RoundedCornerShape(8.dp)).background(brandBrush(fill))
                .border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp)),
        )
        Row(
            Modifier.weight(1f).padding(start = 10.dp).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Suggestions for this tool and spot first (see LocalColorSuggestions), then the Brand
            // Kit's colors when one is on, then a few basics.
            design.distinct().forEach { c -> SwatchDot(c, onSet) }
            if (brand.isNotEmpty()) {
                Box(Modifier.size(width = 1.dp, height = 24.dp).background(MaterialTheme.colorScheme.outlineVariant))
                brand.forEach { b ->
                    Box(
                        Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)).background(brandBrush(b.fill))
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
                            .clickable(onClickLabel = b.name) { onSet(b.taggedFill()) }
                            .swatchSemantics(0, name = b.name.ifBlank { "Brand color" }),
                    )
                }
            }
            Box(Modifier.size(width = 1.dp, height = 24.dp).background(MaterialTheme.colorScheme.outlineVariant))
            common.filter { it !in design }.forEach { c -> SwatchDot(c, onSet) }
            Box(Modifier.size(width = 1.dp, height = 24.dp).background(MaterialTheme.colorScheme.outlineVariant))
            GradientPresets.take(5).forEach { (name, colors) ->
                val stops = colors.mapIndexed { i, c -> GradientStop(i / (colors.size - 1f), Color.fromHex(c)) }
                Box(
                    Modifier.size(width = 40.dp, height = 28.dp).clip(RoundedCornerShape(8.dp))
                        .background(Brush.horizontalGradient(stops.map { UiColor(it.color.argb) }))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
                        .clickable(onClickLabel = name) { onSet(Fill.LinearGradient(stops, 0f)) },
                )
            }
        }
        androidx.compose.material3.FilledTonalIconButton(onClick = onToggle) {
            androidx.compose.material3.Icon(
                androidx.compose.ui.res.painterResource(R.drawable.gt_expand_more),
                contentDescription = if (expanded) "Fewer color options" else "More color options",
                modifier = Modifier.graphicsLayer { rotationZ = turn },
            )
        }
    }
}

@Composable
private fun FullFillEditor(fill: Fill, onDrag: (Fill) -> Unit, onDragEnd: () -> Unit, onSet: (Fill) -> Unit) {
    val kind = fill.kind()
    val stops = fill.stops()
    val aspect = LocalFillAspect.current
    var selected by rememberSaveable { mutableIntStateOf(0) }
    if (kind == FillKind.SOLID) selected = 0
    selected = selected.coerceIn(0, stops.lastIndex)

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // The active Brand Kit's colors first (solid or gradient), tagged with their role.
        val brand = LocalBrandSwatches.current
        if (brand.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Brand", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                brand.forEach { b ->
                    Box(
                        Modifier.size(width = 40.dp, height = 28.dp).clip(RoundedCornerShape(8.dp))
                            .background(brandBrush(b.fill))
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
                            .clickable(onClickLabel = b.name) { onSet(b.taggedFill()) }
                            .swatchSemantics(0, name = b.name.ifBlank { "Brand color" }),
                    )
                }
            }
        }
        // First choice: Solid or Gradient (a sliding switch). Gradient options appear only once Gradient is chosen.
        com.insula.gramtools.core.ui.SegmentedToggle(
            listOf("Solid", "Gradient"),
            selected = if (kind == FillKind.SOLID) 0 else 1,
            onSelect = { i ->
                if (i == 0 && kind != FillKind.SOLID) onSet(build(FillKind.SOLID, listOf(stops[selected]) + stops, fill))
                if (i == 1 && kind == FillKind.SOLID) onSet(build(FillKind.LINEAR, stops, fill))
            },
        )
        if (kind != FillKind.SOLID) {
            // Gradient type.
            val types = FillKind.entries.filter { it != FillKind.SOLID }
            com.insula.gramtools.core.ui.SegmentedToggle(
                types.map { it.label },
                selected = types.indexOf(kind),
                onSelect = { i -> if (types[i] != kind) onSet(build(types[i], stops, fill)) },
            )
            // Ready-made gradients, including pairs of colors from your design.
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val fromDesign = com.insula.gramtools.core.ui.LocalColorSuggestions.current.let { c ->
                    c.zipWithNext().take(5).map { (x, y) -> "From your design" to listOf("#%08X".format(x), "#%08X".format(y)) }
                }
                (fromDesign + GradientPresets).forEach { (name, colors) ->
                    val presetStops = colors.mapIndexed { i, c -> GradientStop(i / (colors.size - 1f), Color.fromHex(c)) }
                    Box(
                        Modifier.size(width = 44.dp, height = 28.dp).clip(RoundedCornerShape(8.dp))
                            .background(Brush.horizontalGradient(presetStops.map { UiColor(it.color.argb) }))
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
                            .clickable(onClickLabel = name) { onSet(fill.withStops(presetStops)) },
                    )
                }
            }
        }
        if (kind != FillKind.SOLID) {
            // Preview of the gradient, then its color stops: tap one to edit it.
            Box(
                Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp))
                    .background(Brush.horizontalGradient(*stops.map { it.offset to UiColor(it.color.argb) }.toTypedArray())),
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                stops.forEachIndexed { i, st ->
                    Box(
                        Modifier.size(30.dp).clip(CircleShape).background(UiColor(st.color.argb))
                            .border(if (i == selected) 3.dp else 1.dp, if (i == selected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant, CircleShape)
                            .clickable { selected = i }
                            .swatchSemantics(st.color.argb, selected = i == selected, name = "Color stop ${i + 1}, ${com.insula.gramtools.core.model.ColorNames.describe(st.color.argb)}"),
                    )
                }
                TextButton(onClick = {
                    // New stop halfway to the next one, same color as the selected stop.
                    val a = stops[selected]
                    val b = stops.getOrNull(selected + 1) ?: stops[selected - 1]
                    val list = (stops + GradientStop((a.offset + b.offset) / 2f, a.color)).sortedBy { it.offset }
                    onSet(fill.withStops(list))
                }, enabled = stops.size < 8) { Text("+ Stop") }
                TextButton(onClick = {
                    onSet(fill.withStops(stops.filterIndexed { i, _ -> i != selected }))
                    selected = (selected - 1).coerceAtLeast(0)
                }, enabled = stops.size > 2) { Text("Remove") }
                TextButton(onClick = {
                    // Reverse: the colors swap ends, each stop mirrored across the gradient.
                    onSet(fill.withStops(stops.map { it.copy(offset = 1f - it.offset) }.reversed()))
                    selected = stops.lastIndex - selected
                }) { Text("Reverse") }
            }
            // Stop position, kept between its neighbors so stops stay in order.
            val lo = stops.getOrNull(selected - 1)?.offset ?: 0f
            val hi = stops.getOrNull(selected + 1)?.offset ?: 1f
            SliderRow("Position", stops[selected].offset.coerceIn(lo, hi), lo..maxOf(hi, lo + 0.001f), { "${(it * 100).roundToInt()}%" },
                // Kept between its neighbours (and within 0..1): out-of-order stops are not a valid gradient.
                { v -> onDrag(fill.withStops(stops.toMutableList().also { it[selected] = it[selected].copy(offset = v.coerceIn(lo, hi).coerceIn(0f, 1f)) })) }, onDragEnd)
            when (fill) {
                is Fill.LinearGradient -> AngleRow("Angle", fill.angleDegrees, { a -> onDrag(fill.rotatedTo(a, aspect)) }, onDragEnd, default = 90f)
                is Fill.SweepGradient -> AngleRow("Rotate", fill.angleDegrees, { a -> onDrag(fill.copy(angleDegrees = a)) }, onDragEnd)
                is Fill.RadialGradient -> SliderRow("Size", fill.radius, 0.1f..1.5f, { "${(it * 100).roundToInt()}%" }, { r -> onDrag(fill.copy(radius = r)) }, onDragEnd)
                else -> Unit
            }
        }
        fun withColor(argb: Int): Fill =
            if (kind == FillKind.SOLID) Fill.Solid(Color(argb))
            else fill.withStops(stops.toMutableList().also { it[selected] = it[selected].copy(color = Color(argb)) })
        ColorPicker(
            argb = stops[selected].color.argb,
            onChange = { onDrag(withColor(it)) },
            onChangeFinished = onDragEnd,
            onPick = { onSet(withColor(it)) },
        )
    }
}

/** Gradient presets shown in every fill editor: name to colors (start → end). */
val GradientPresets: List<Pair<String, List<String>>> = listOf(
    "Sunset" to listOf("#FFFF5F6D", "#FFFFC371"),
    "Ocean" to listOf("#FF2193B0", "#FF6DD5ED"),
    "Violet" to listOf("#FF7F00FF", "#FFE100FF"),
    "Mint" to listOf("#FF00B09B", "#FF96C93D"),
    "Fire" to listOf("#FFF12711", "#FFF5AF19"),
    "Sky" to listOf("#FF56CCF2", "#FF2F80ED"),
    "Rose gold" to listOf("#FFB76E79", "#FFE8C1A0"),
    "Insta" to listOf("#FFF58529", "#FFDD2A7B", "#FF8134AF", "#FF515BD4"),
    "Night" to listOf("#FF0F2027", "#FF203A43", "#FF2C5364"),
    "Peach" to listOf("#FFED4264", "#FFFFEDBC"),
    "Lime" to listOf("#FF56AB2F", "#FFA8E063"),
    "Mono" to listOf("#FF000000", "#FFFFFFFF"),
    "Aurora" to listOf("#FF00C9FF", "#FF92FE9D"),
    "Candy" to listOf("#FFFC5C7D", "#FF6A82FB"),
    "Lagoon" to listOf("#FF43CEA2", "#FF185A9D"),
    "Mango" to listOf("#FFFFE259", "#FFFFA751"),
    "Berry" to listOf("#FF8E2DE2", "#FF4A00E0"),
    "Coral" to listOf("#FFFF9966", "#FFFF5E62"),
    "Steel" to listOf("#FF757F9A", "#FFD7DDE8"),
    "Forest" to listOf("#FF134E5E", "#FF71B280"),
    "Blush" to listOf("#FFFFDDE1", "#FFEE9CA7"),
    "Cosmic" to listOf("#FF0F0C29", "#FF302B63", "#FF24243E"),
    "Rainbow" to listOf("#FFFF0000", "#FFFFA500", "#FFFFFF00", "#FF00C853", "#FF2962FF", "#FFAA00FF"),
    "Gold" to listOf("#FFBF953F", "#FFFCF6BA", "#FFB38728", "#FFFBF5B7"),
    "Silver" to listOf("#FF8E9EAB", "#FFEEF2F3"),
    "Ember" to listOf("#FF200122", "#FF6F0000"),
    "Seafoam" to listOf("#FFA8FF78", "#FF78FFD6"),
    "Lavender" to listOf("#FFE0C3FC", "#FF8EC5FC"),
    "Duotone" to listOf("#FF141418", "#FF2F6BFF"),
    "Fade out" to listOf("#00000000", "#CC000000"),
)

/** The width of what's being filled over its height: its gradient's ends are kept as shares of each. */
val LocalFillAspect = androidx.compose.runtime.compositionLocalOf { 1f }

/**
 * Turns a linear gradient to [degrees] around the middle of its ends, keeping its length, as seen
 * on something [aspect] times as wide as it's high.
 */
fun Fill.LinearGradient.rotatedTo(degrees: Float, aspect: Float = 1f): Fill.LinearGradient {
    val st = start
    val en = end
    if (st == null || en == null) return copy(angleDegrees = degrees)
    val mx = (st.x + en.x) / 2f
    val my = (st.y + en.y) / 2f
    val half = kotlin.math.hypot((en.x - st.x) * aspect, en.y - st.y) / 2f
    val r = Math.toRadians(degrees.toDouble())
    val dx = (kotlin.math.cos(r) * half / aspect).toFloat()
    val dy = (kotlin.math.sin(r) * half).toFloat()
    return copy(angleDegrees = degrees, start = Vec2(mx - dx, my - dy), end = Vec2(mx + dx, my + dy))
}

private fun brandBrush(f: Fill): Brush = when (f) {
    is Fill.Solid -> androidx.compose.ui.graphics.SolidColor(UiColor(f.color.argb))
    is Fill.LinearGradient -> Brush.horizontalGradient(f.stops.map { UiColor(it.color.argb) })
    is Fill.RadialGradient -> Brush.radialGradient(f.stops.map { UiColor(it.color.argb) })
    is Fill.SweepGradient -> Brush.sweepGradient(f.stops.map { UiColor(it.color.argb) })
    else -> androidx.compose.ui.graphics.SolidColor(UiColor(0xFFCCCCCC))
}
