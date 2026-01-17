package org.aisee.template_codebase.bookmark

/**
 * Data class representing a saved bookmark.
 */
data class Bookmark(
    val id: String,
    val url: String,
    val title: String,
    val summary: String,
    val timestamp: Long = System.currentTimeMillis()
)

