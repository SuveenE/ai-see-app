package org.aisee.template_codebase.bookmark

import android.content.Context
import android.util.Log
import com.google.gson.Gson
import java.io.File

/**
 * Data class representing the user's personal profile for personalized content.
 */
data class UserProfile(
    val name: String = "",
    val interests: List<String> = emptyList(),
    val profession: String = "",
    val readingStyle: ReadingStyle = ReadingStyle.CONVERSATIONAL,
    val additionalContext: String = ""
) {
    /**
     * Converts profile to a prompt-friendly string for Gemini.
     */
    fun toPromptContext(): String {
        val parts = mutableListOf<String>()
        
        if (name.isNotBlank()) {
            parts.add("The reader's name is $name.")
        }
        if (profession.isNotBlank()) {
            parts.add("They work as a $profession.")
        }
        if (interests.isNotEmpty()) {
            parts.add("Their interests include: ${interests.joinToString(", ")}.")
        }
        if (additionalContext.isNotBlank()) {
            parts.add(additionalContext)
        }
        parts.add("Preferred reading style: ${readingStyle.description}.")
        
        return if (parts.isNotEmpty()) {
            "READER PROFILE:\n${parts.joinToString("\n")}"
        } else {
            ""
        }
    }
}

/**
 * Reading style preferences for content generation.
 */
enum class ReadingStyle(val description: String) {
    CONVERSATIONAL("Friendly and conversational, like talking to a friend"),
    PROFESSIONAL("Professional and informative, suitable for work context"),
    CASUAL("Casual and relaxed, easy to listen to"),
    DETAILED("Detailed and thorough, covering all important points"),
    SIMPLIFIED("Simple and easy to understand, avoiding jargon")
}

/**
 * Manages user profile storage.
 */
class UserProfileStorage(private val context: Context) {

    private val gson = Gson()
    private val profileFile: File
        get() = File(context.filesDir, PROFILE_FILENAME)

    /**
     * Saves the user profile.
     */
    fun saveProfile(profile: UserProfile) {
        try {
            val json = gson.toJson(profile)
            profileFile.writeText(json)
            Log.d(TAG, "Profile saved successfully")
        } catch (e: Exception) {
            Log.e(TAG, "Error saving profile", e)
        }
    }

    /**
     * Retrieves the user profile.
     */
    fun getProfile(): UserProfile {
        return try {
            if (!profileFile.exists()) {
                UserProfile()
            } else {
                val json = profileFile.readText()
                gson.fromJson(json, UserProfile::class.java) ?: UserProfile()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error reading profile", e)
            UserProfile()
        }
    }

    /**
     * Updates specific fields of the profile.
     */
    fun updateProfile(
        name: String? = null,
        interests: List<String>? = null,
        profession: String? = null,
        readingStyle: ReadingStyle? = null,
        additionalContext: String? = null
    ) {
        val current = getProfile()
        val updated = current.copy(
            name = name ?: current.name,
            interests = interests ?: current.interests,
            profession = profession ?: current.profession,
            readingStyle = readingStyle ?: current.readingStyle,
            additionalContext = additionalContext ?: current.additionalContext
        )
        saveProfile(updated)
    }

    companion object {
        private const val TAG = "UserProfileStorage"
        private const val PROFILE_FILENAME = "user_profile.json"
    }
}

