package com.insula.gramtools.core.storage

/**
 * Every editor toolbar group and the tools in it, in the default order. The editor shows the
 * groups and tools that fit the selection, in the order the user arranged in Settings.
 */
object ToolCatalog {
    data class Tool(val id: String, val label: String)
    data class Group(val id: String, val label: String, val tools: List<Tool>)

    val groups: List<Group> = listOf(
        Group("text", "Text", listOf(
            Tool("styles", "Styles"), Tool("edit", "Edit text"), Tool("font", "Font"), Tool("size", "Size"),
            Tool("color", "Color"), Tool("format", "Format"), Tool("highlight", "Highlight"),
            Tool("outline", "Outline"), Tool("shadow", "Shadow"),
        )),
        Group("lines", "Lines", listOf(Tool("align", "Align"), Tool("spacing", "Spacing"), Tool("curve", "Curve"))),
        Group("box", "Box (behind text)", listOf(Tool("fill", "Fill & size"), Tool("border", "Border"), Tool("shadow", "Shadow"))),
        Group("photo", "Photo", listOf(
            Tool("crop", "Crop"), Tool("mask", "Mask"), Tool("adjust", "Adjust"), Tool("blur", "Blur"),
            Tool("flip", "Flip"), Tool("replace", "Replace"),
        )),
        Group("look", "Shape / Frame", listOf(
            Tool("arrow", "Arrow"), Tool("fill", "Fill"), Tool("border", "Border"), Tool("corners", "Corners"),
            Tool("shadow", "Shadow"), Tool("to_text", "To text box"),
        )),
        Group("layout", "Layout", listOf(
            Tool("align", "Align"), Tool("position", "Position"), Tool("size", "Size"), Tool("rotate", "Rotate"),
            Tool("arrange", "Arrange"), Tool("opacity", "Opacity"),
        )),
        Group("object", "Object", listOf(
            Tool("duplicate", "Duplicate"), Tool("delete", "Delete"), Tool("group", "Group"), Tool("ungroup", "Ungroup"),
            Tool("select_multiple", "Select multiple"),
        )),
        Group("template", "Template", listOf(Tool("use_background", "Use as background"), Tool("placeholder", "Placeholder"))),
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
