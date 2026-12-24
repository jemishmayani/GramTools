package com.insula.gramtools.core.storage

/** The orders Home can show designs in. */
enum class HomeSort(val label: String) {
    EDITED("Last edited first"),
    OLDEST("Oldest edit first"),
    NAME("Name, A to Z"),
    KIND("Format"),
}

/** Home's designs as they're looked for: the ones that match, in the chosen order. */
object HomeOrder {
    /** The words a design's format goes by, for searching and for ordering by format. */
    fun kindName(meta: ProjectMeta): String = when (meta.kind) {
        com.insula.gramtools.core.model.ProjectKind.POST -> "Post"
        com.insula.gramtools.core.model.ProjectKind.STORY -> "Story"
        com.insula.gramtools.core.model.ProjectKind.REEL -> "Reel"
        com.insula.gramtools.core.model.ProjectKind.CAROUSEL -> "Carousel"
    }

    /** The longest a folder's name can be. */
    const val FOLDER_NAME = 30

    /** The folders [designs] are in, by name, with how many are in each. */
    fun folders(designs: List<ProjectMeta>): List<Pair<String, Int>> = designs.filter { it.folder.isNotEmpty() }
        .groupingBy { it.folder }.eachCount().toList().sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.first })

    /** [typed] as a folder's name: one of [folders] when it only differs in capitals. */
    fun folderName(typed: String, folders: List<String>): String {
        val name = typed.trim().replace(Regex("\\s+"), " ").take(FOLDER_NAME).trim()
        return folders.firstOrNull { it.equals(name, ignoreCase = true) } ?: name
    }

    /**
     * [designs] whose name or format has every word of [query], in the order of [sort]. Designs that
     * order the same (the same name, the same format) stay newest first.
     */
    fun <T> shown(designs: List<T>, query: String, sort: HomeSort, meta: (T) -> ProjectMeta): List<T> {
        val words = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val found = if (words.isEmpty()) designs else designs.filter { d ->
            val m = meta(d)
            words.all { w -> m.name.contains(w, ignoreCase = true) || kindName(m).startsWith(w, ignoreCase = true) }
        }
        val newest = found.sortedByDescending { meta(it).updatedAt }
        return when (sort) {
            HomeSort.EDITED -> newest
            HomeSort.OLDEST -> newest.asReversed()
            HomeSort.NAME -> newest.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { meta(it).name })
            HomeSort.KIND -> newest.sortedBy { meta(it).kind.ordinal }
        }
    }
}

/** When Home offers to back up: only when there's something to lose, and not again soon after "Later". */
object BackupReminder {
    private const val DAY = 24L * 60 * 60 * 1000

    /** Fewer designs than this aren't worth a reminder yet. */
    const val FEWEST = 3

    /** A backup this recent is good enough. */
    const val FRESH_MS = 14 * DAY

    /** How long "Later" puts it off. */
    const val LATER_MS = 7 * DAY

    /**
     * What to say, or null for nothing: [edits] are when each design was last changed, [lastBackup]
     * and [putOff] as kept in the settings.
     */
    fun words(edits: List<Long>, lastBackup: Long?, putOff: Long?, now: Long): String? {
        if (putOff != null && now < putOff) return null
        if (lastBackup == null) {
            return if (edits.size < FEWEST) null else "Your ${edits.size} designs are only on this phone. A backup keeps them safe if it's lost."
        }
        val changed = edits.count { it > lastBackup }
        if (changed == 0 || now - lastBackup < FRESH_MS) return null
        return (if (changed == 1) "1 design is" else "$changed designs are") + " new or changed since your last backup, ${(now - lastBackup) / DAY} days ago."
    }
}
