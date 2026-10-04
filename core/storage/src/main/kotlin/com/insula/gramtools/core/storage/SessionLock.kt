package com.insula.gramtools.core.storage

import java.io.File

/**
 * Detects sessions that ended abnormally. The lock file exists only while a project is open,
 * so finding it at launch means the app was killed or crashed with that project open.
 */
class SessionLock(root: File) {
    private val file = File(root, "session.lock")

    /** Id of the project that was open when the last session ended abnormally, or null. */
    fun previousSessionProjectId(): String? =
        if (file.isFile) file.readText().trim().ifEmpty { null } else null

    fun markOpen(projectId: String) = AtomicFiles.write(file, projectId)

    fun markClosed() {
        file.delete()
    }
}
