package com.insula.gramtools.core.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import com.insula.gramtools.core.model.ColorNames

/**
 * What TalkBack says for a color swatch: its everyday name ("light blue"), that it's a button, and
 * whether it's the current color. [name] replaces the color's name (a Brand Kit color's own name).
 */
fun Modifier.swatchSemantics(argb: Int, selected: Boolean? = null, name: String? = null): Modifier = semantics {
    contentDescription = name ?: ColorNames.describe(argb)
    role = Role.Button
    if (selected != null) this.selected = selected
}
