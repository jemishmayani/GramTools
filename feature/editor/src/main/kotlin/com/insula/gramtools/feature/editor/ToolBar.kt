package com.insula.gramtools.feature.editor

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.insula.gramtools.core.ui.GtIconButton
import com.insula.gramtools.core.ui.LocalPop
import com.insula.gramtools.core.ui.LocalToolLabels
import com.insula.gramtools.core.ui.LocalToolNameWidth
import com.insula.gramtools.core.ui.LocalToolTint
import com.insula.gramtools.core.ui.Motion
import com.insula.gramtools.core.ui.Pop
import kotlinx.coroutines.launch

/** One toolbar tool: its id (as in [com.insula.gramtools.core.storage.ToolCatalog]) and its button. */
internal class ToolSpec(val id: String, /** Its panel is open. */ val open: Boolean = false, val content: @Composable () -> Unit)

/** A toolbar group: its id, the name on its tab, and the tools that apply to the selection. */
internal class ToolGroupSpec(val id: String, val label: String, val tools: List<ToolSpec>)

/** A button that's always in the toolbar's corner, whatever is scrolled below it. */
internal class CornerTool(@DrawableRes val icon: Int, val label: String, val onClick: () -> Unit)

/** The [tools] that apply (the others are null) as one group. */
internal fun toolGroup(id: String, label: String, vararg tools: ToolSpec?) = ToolGroupSpec(id, label, tools.filterNotNull())

/**
 * The editor's tools. On top, what's always one tap away: a cross to let go of the selection
 * ([onClose]), a tab for each of the [groups], and the [corner] (Duplicate, Delete). Under it, every
 * tool in one row, in the groups' order: a tab slides the row to its group, and sliding the row
 * lights up the tab it's at, so nothing is hidden and nothing is more than two taps away.
 *
 * On a tablet the groups are stacked in the rail, each under its name.
 */
@Composable
internal fun ToolBar(groups: List<ToolGroupSpec>, corner: List<CornerTool> = emptyList(), closeLabel: String = "Deselect", onClose: (() -> Unit)? = null) {
    val shown = groups.filter { it.tools.isNotEmpty() }
    if (LocalToolRail.current) {
        Column(Modifier.width(RAIL_WIDTH - 16.dp)) {
            if (onClose != null || corner.isNotEmpty()) Row(Modifier.fillMaxWidth()) {
                CornerButtons(corner, closeLabel, onClose)
            }
            shown.forEachIndexed { i, g ->
                if (i > 0) ToolDivider()
                ToolGroup(g.label, Pop.pastel(i)) { Tools(g) }
            }
        }
        return
    }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    // Where each group starts in the row, and the one tapped last (until the row is slid by hand).
    val starts = remember { mutableStateMapOf<String, Int>() }
    var tapped by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(scroll) { scroll.interactionSource.interactions.collect { if (it is DragInteraction.Start) tapped = null } }
    // The tool in use lights its own tab, wherever it was opened from.
    val using = shown.firstOrNull { g -> g.tools.any { it.open } }?.id
    LaunchedEffect(using) { if (using != null) tapped = using }
    val lead = with(LocalDensity.current) { 28.dp.roundToPx() }
    val ids = shown.map { it.id }
    val at by remember(ids) {
        derivedStateOf {
            when {
                tapped in ids -> tapped
                scroll.maxValue > 0 && scroll.value >= scroll.maxValue -> ids.lastOrNull()
                else -> ids.lastOrNull { id -> (starts[id] ?: Int.MAX_VALUE) <= scroll.value + lead } ?: ids.firstOrNull()
            }
        }
    }
    Column {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onClose != null) CornerButtons(emptyList(), closeLabel, onClose)
            val tabs = rememberScrollState()
            Row(
                Modifier.weight(1f).horizontalScroll(tabs).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                shown.forEachIndexed { i, g ->
                    key(g.id) {
                        Tab(g.label, Pop.pastel(i), g.id == at, tabs) {
                            tapped = g.id
                            scope.launch { scroll.animateScrollTo(starts[g.id] ?: 0, Motion.medium()) }
                        }
                    }
                }
            }
            CornerButtons(corner, closeLabel, null)
        }
        Row(
            Modifier.fillMaxWidth().heightIn(min = 72.dp).horizontalScroll(scroll).padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 8.dp),
            verticalAlignment = Alignment.Top,
        ) {
            shown.forEachIndexed { i, g ->
                key(g.id) {
                    Row(Modifier.onPlaced { starts[g.id] = it.positionInParent().x.toInt() }, verticalAlignment = Alignment.Top) {
                        if (i > 0) ToolDivider()
                        CompositionLocalProvider(LocalToolTint provides Pop.pastel(i), LocalToolNameWidth provides 128.dp) {
                            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) { Tools(g) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Tools(g: ToolGroupSpec) = g.tools.forEach { t -> key(g.id, t.id) { t.content() } }

@Composable
private fun CornerButtons(corner: List<CornerTool>, closeLabel: String, onClose: (() -> Unit)?) = CompositionLocalProvider(LocalToolLabels provides false) {
    if (onClose != null) GtIconButton(com.insula.gramtools.core.ui.R.drawable.gt_close, closeLabel, onClose)
    corner.forEach { c -> GtIconButton(c.icon, c.label, c.onClick) }
}

/** A group's name over the tools: filled with the group's color when the row is at it. */
@Composable
private fun Tab(label: String, color: Color, on: Boolean, tabs: ScrollState, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    val fill by animateColorAsState(if (on) color else color.copy(alpha = 0f), Motion.quick(), label = "tab")
    val ink by animateColorAsState(if (on) Pop.Ink else MaterialTheme.colorScheme.onSurfaceVariant, Motion.quick(), label = "tabInk")
    // The lit tab is kept in sight.
    var from by remember { mutableStateOf(0) }
    var to by remember { mutableStateOf(0) }
    LaunchedEffect(on) {
        if (!on || to == 0) return@LaunchedEffect
        if (from < tabs.value) tabs.animateScrollTo(from, Motion.medium()) else if (to > tabs.value + tabs.viewportSize) tabs.animateScrollTo(to - tabs.viewportSize, Motion.medium())
    }
    Box(
        Modifier.onPlaced { from = it.positionInParent().x.toInt(); to = from + it.size.width }
            .height(48.dp).clickable(interactionSource = null, indication = null, role = Role.Tab, onClick = onClick)
            .semantics { selected = on; contentDescription = "$label tools" },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label, style = MaterialTheme.typography.labelLarge, color = ink, maxLines = 1,
            modifier = Modifier.clip(shape).background(fill)
                .border(Pop.Outline, if (on) LocalPop.current.line else Color.Transparent, shape)
                .padding(horizontal = 11.dp, vertical = 6.dp),
        )
    }
}

/** Where the toolbar sits: along the bottom on phones, down the right edge on tablets. */
@Composable
internal fun EditorBottomBar(content: @Composable () -> Unit) {
    SideEffect { PerfProbe.count("Toolbar rebuild") }
    if (LocalWideEditor.current) {
        // Tablet: a rail down the right edge, groups stacked, scrolling when they don't fit.
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxHeight()) {
            Row {
                VerticalDivider(thickness = Pop.Outline, color = LocalPop.current.line)
                Column(
                    // The screen's padding already keeps it clear of the navigation bar.
                    Modifier.fillMaxHeight().width(RAIL_WIDTH).verticalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                ) {
                    CompositionLocalProvider(LocalToolRail provides true, content = content)
                }
            }
        }
        return
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.navigationBarsPadding()) {
            HorizontalDivider(thickness = Pop.Outline, color = LocalPop.current.line)
            content()
        }
    }
}

/** True inside the tablet's tool rail. */
private val LocalToolRail = staticCompositionLocalOf { false }

/** How wide the tablet's tool rail is: two tool tiles with their labels. */
private val RAIL_WIDTH = 184.dp

/** A labeled group of related tools (in the Add panel, and in the tablet's rail). */
@Composable
internal fun ToolGroup(
    label: String,
    /** The group's pastel: its label pill and its tiles take it (Pastel Pop). */
    tint: Color? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val rail = LocalToolRail.current
    Column(if (rail) Modifier.fillMaxWidth().padding(bottom = 4.dp) else Modifier) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
            color = if (tint != null) Pop.Ink else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier
                .padding(start = 6.dp, bottom = 4.dp)
                .then(
                    if (tint != null) Modifier.clip(RoundedCornerShape(50)).background(tint).padding(horizontal = 8.dp, vertical = 2.dp)
                    else Modifier,
                ),
        )
        CompositionLocalProvider(LocalToolTint provides tint) {
            if (rail) ToolGroupGrid(content)
            else Row(verticalAlignment = Alignment.CenterVertically, content = content)
        }
    }
}

/** A tool group's tiles on the tablet rail: two a row. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToolGroupGrid(content: @Composable RowScope.() -> Unit) = FlowRow(
    maxItemsInEachRow = 2,
    horizontalArrangement = Arrangement.spacedBy(4.dp),
    verticalArrangement = Arrangement.spacedBy(2.dp),
    content = { content() },
)

/** A thin line between groups of related tools. */
@Composable
internal fun ToolDivider() = Box(
    if (LocalToolRail.current) Modifier.padding(vertical = 6.dp).fillMaxWidth().height(2.dp).background(MaterialTheme.colorScheme.outlineVariant)
    else Modifier.padding(horizontal = 6.dp).padding(top = 4.dp).width(2.dp).height(40.dp).background(MaterialTheme.colorScheme.outlineVariant),
)
