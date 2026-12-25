package com.insula.gramtools.core.storage

/**
 * Every editor toolbar group and the tools in it, in the default order. The editor shows the
 * groups and tools that fit the selection, in the order the user arranged in Settings.
 */
object ToolCatalog {
    data class Tool(val id: String, val label: String)
    data class Group(val id: String, val label: String, val tools: List<Tool>)

    // Default order (2026-12-25): every kind of layer has the same tabs in the same order (what it is,
    // how it looks, how it moves, where it goes, the rest), with the most used tools first in each.
    // Duplicate and Delete aren't here: they're always in the toolbar's corner.
    val groups: List<Group> = listOf(
        Group("clip", "Clip", listOf(
            Tool("clip_trim", "Trim"), Tool("clip_cut", "Cut"), Tool("clip_edit", "Speed & sound"), Tool("clip_length", "Length"),
            Tool("clip_add_after", "Add after"), Tool("clip_earlier", "Move earlier"), Tool("clip_later", "Move later"), Tool("clip_cover", "Use as cover"),
        )),
        Group("collage", "Collage", listOf(
            Tool("collage_layout", "Layout"), Tool("collage_spacing", "Style"), Tool("collage_fill", "Add photos or videos"), Tool("collage_swap", "Swap"),
            Tool("collage_shuffle", "Shuffle"), Tool("collage_arrange", "Best fit"), Tool("collage_reset", "Reset"),
            Tool("collage_select", "Whole collage"), Tool("collage_ungroup", "Ungroup"),
        )),
        Group("edit", "Photo", listOf(
            Tool("filters", "Filters"), Tool("adjust", "Adjust"), Tool("crop", "Crop"), Tool("replace", "Replace"),
            Tool("cutout", "Remove background"), Tool("cutout_back", "Put background back"), Tool("blur", "Blur"), Tool("flip", "Flip"), Tool("flip_v", "Flip vertically"),
        )),
        Group("text", "Text", listOf(
            Tool("edit", "Edit text"), Tool("styles", "Styles"), Tool("font", "Font"), Tool("size", "Size"), Tool("color", "Color"),
            Tool("format", "Format"), Tool("align", "Align"), Tool("spacing", "Spacing"),
        )),
        Group("effects", "Text effects", listOf(
            Tool("outline", "Outline"), Tool("shadow", "Shadow"), Tool("highlight", "Highlight"), Tool("curve", "Curve"), Tool("opacity", "Opacity"),
            Tool("fill", "Box"), Tool("border", "Box border"), Tool("box_shadow", "Box shadow"),
        )),
        Group("style", "Style", listOf(
            Tool("fill", "Fill"), Tool("arrow", "Arrow"), Tool("looks", "Looks"), Tool("border", "Border"), Tool("corners", "Corners"),
            Tool("shadow", "Shadow"), Tool("mask", "Mask"), Tool("opacity", "Opacity"), Tool("to_text", "To text box"),
        )),
        Group("motion", "Motion", listOf(Tool("animate", "Animate"), Tool("transition", "Transition"), Tool("length", "Length"))),
        Group("arrange", "Place", listOf(
            Tool("align", "Align"), Tool("arrange", "Layer order"), Tool("size", "Size"), Tool("position", "Position"),
            Tool("rotate", "Rotate"), Tool("move_slide", "Move to slide"), Tool("pin", "Pin"),
        )),
        Group("object", "More", listOf(
            Tool("select_multiple", "Select multiple"), Tool("group", "Group"), Tool("ungroup", "Ungroup"), Tool("copy", "Copy"),
            Tool("use_background", "Use as background"), Tool("placeholder", "Placeholder"),
        )),
    )
}

/**
 * The user's toolbar arrangement: the order of the groups, and of the tools inside each group.
 * Anything not mentioned (e.g. tools added in a later version) keeps its default place at the end.
 */
@kotlinx.serialization.Serializable
data class ToolOrder(
    val groups: List<String> = emptyList(),
    val tools: Map<String, List<String>> = emptyMap(),
) {
    /** [ids] sorted by the saved [order]; unknown ones follow in their given order. */
    private fun arrange(ids: List<String>, order: List<String>): List<String> {
        val known = order.filter { it in ids }
        return known + ids.filter { it !in known }
    }

    fun groupOrder(): List<String> = arrange(ToolCatalog.groups.map { it.id }, groups)

    fun toolOrder(group: String): List<String> =
        arrange(ToolCatalog.groups.firstOrNull { it.id == group }?.tools?.map { it.id }.orEmpty(), tools[group].orEmpty())

    /** Moves group [id] one place earlier (-1) or later (+1). */
    fun moveGroup(id: String, by: Int): ToolOrder = copy(groups = moved(groupOrder(), id, by))

    /** Moves [tool] within [group] one place earlier (-1) or later (+1). */
    fun moveTool(group: String, tool: String, by: Int): ToolOrder = copy(tools = tools + (group to moved(toolOrder(group), tool, by)))

    private fun moved(list: List<String>, id: String, by: Int): List<String> {
        val i = list.indexOf(id)
        val j = i + by
        if (i < 0 || j !in list.indices) return list
        return list.toMutableList().also { it[i] = list[j]; it[j] = id }
    }

    val isDefault: Boolean get() = groups.isEmpty() && tools.values.all { it.isEmpty() }
}
