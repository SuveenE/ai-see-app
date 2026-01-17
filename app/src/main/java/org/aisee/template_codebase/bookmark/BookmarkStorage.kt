package org.aisee.template_codebase.bookmark

import android.content.Context
import android.util.Log
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.io.File

/**
 * Handles reading and writing bookmarks to a JSON file.
 */
class BookmarkStorage(private val context: Context) {

    private val gson = Gson()
    private val bookmarksFile: File
        get() = File(context.filesDir, BOOKMARKS_FILENAME)

    /**
     * Saves a new bookmark to storage.
     */
    fun saveBookmark(bookmark: Bookmark) {
        val bookmarks = getAllBookmarks().toMutableList()
        bookmarks.add(0, bookmark) // Add to beginning (most recent first)
        writeBookmarks(bookmarks)
        Log.d(TAG, "Saved bookmark: ${bookmark.url}")
    }

    /**
     * Retrieves all saved bookmarks.
     */
    fun getAllBookmarks(): List<Bookmark> {
        return try {
            if (!bookmarksFile.exists()) {
                emptyList()
            } else {
                val json = bookmarksFile.readText()
                val type = object : TypeToken<List<Bookmark>>() {}.type
                gson.fromJson(json, type) ?: emptyList()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error reading bookmarks", e)
            emptyList()
        }
    }

    /**
     * Retrieves a bookmark by index.
     * @param index Zero-based index
     * @return Bookmark at index, or null if not found
     */
    fun getBookmarkAt(index: Int): Bookmark? {
        val bookmarks = getAllBookmarks()
        return if (index in bookmarks.indices) {
            bookmarks[index]
        } else {
            null
        }
    }

    /**
     * Deletes a bookmark by ID.
     */
    fun deleteBookmark(id: String) {
        val bookmarks = getAllBookmarks().toMutableList()
        bookmarks.removeAll { it.id == id }
        writeBookmarks(bookmarks)
        Log.d(TAG, "Deleted bookmark: $id")
    }

    /**
     * Gets the total count of bookmarks.
     */
    fun getBookmarkCount(): Int = getAllBookmarks().size

    private fun writeBookmarks(bookmarks: List<Bookmark>) {
        try {
            val json = gson.toJson(bookmarks)
            bookmarksFile.writeText(json)
        } catch (e: Exception) {
            Log.e(TAG, "Error writing bookmarks", e)
        }
    }

    companion object {
        private const val TAG = "BookmarkStorage"
        private const val BOOKMARKS_FILENAME = "bookmarks.json"
    }
}

