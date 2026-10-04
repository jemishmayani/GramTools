package com.insula.gramtools.core.editing

import com.insula.gramtools.core.model.Project

/**
 * A change to the document. Every edit goes through a Command; nothing edits a Project directly.
 * Must be pure, and must return the SAME instance when nothing changes so no history entry is made.
 */
fun interface Command {
    fun apply(project: Project): Project
}
