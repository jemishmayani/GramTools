package com.insula.gramtools.core.storage

/** What a finished backup or restore says. */
object BackupMessages {
    fun backedUp(c: BackupCount): String {
        val made = listing(c)
        val skipped = if (c.unreadable > 0) " ${things(c.unreadable)} couldn't be read, so ${if (c.unreadable == 1) "it isn't" else "they aren't"} in the file." else ""
        return (if (made.isEmpty()) "Backed up your settings. There are no designs yet." else "Backed up $made.") + skipped
    }

    fun restored(c: BackupCount): String {
        val made = listing(c)
        return buildList {
            add(
                when {
                    made.isNotEmpty() -> "Restored $made."
                    c.alreadyHere > 0 && c.unreadable == 0 && c.complete -> "Everything in that backup is already here."
                    else -> "Nothing new was restored."
                },
            )
            if (made.isNotEmpty() && c.alreadyHere > 0) add("${c.alreadyHere} ${if (c.alreadyHere == 1) "was" else "were"} already here.")
            if (c.unreadable > 0) add("${things(c.unreadable)} couldn't be read.")
            if (!c.complete) add("The file is cut short, so some things may be missing. Try copying it to the phone again.")
        }.joinToString(" ")
    }

    private fun things(n: Int) = if (n == 1) "1 design" else "$n designs"

    /** "12 designs, 3 templates and 1 font", or nothing. */
    private fun listing(c: BackupCount): String {
        val parts = listOf(c.designs to "design", c.templates to "template", c.brandKits to "Brand Kit", c.fonts to "font")
            .filter { it.first > 0 }.map { (n, what) -> if (n == 1) "1 $what" else "$n ${what}s" }
        return if (parts.size < 2) parts.joinToString() else parts.dropLast(1).joinToString(", ") + " and " + parts.last()
    }
}
