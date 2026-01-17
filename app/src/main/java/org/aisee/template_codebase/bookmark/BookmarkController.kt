package org.aisee.template_codebase.bookmark

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.aisee.template_codebase.ai.GeminiService
import org.aisee.template_codebase.tts.AiseeTtsService
import java.util.UUID

/**
 * Controller that orchestrates the bookmark capture flow:
 * Screenshot -> URL Extraction -> HTML Fetch -> Personalized Summarization -> TTS Audio -> Save
 */
class BookmarkController(
    private val context: Context,
    private val ttsService: AiseeTtsService
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    
    private val geminiService = GeminiService()
    private val webFetcher = WebFetcher()
    private val bookmarkStorage = BookmarkStorage(context)
    private val userProfileStorage = UserProfileStorage(context)
    
    private var isProcessing = false

    /**
     * Processes a screenshot to extract URL, fetch content, summarize with personalization,
     * generate TTS audio, and save bookmark.
     * @param bitmap The screenshot of the browser
     * @param onComplete Callback when processing completes (success or failure)
     */
    fun processScreenshot(bitmap: Bitmap, onComplete: ((Boolean) -> Unit)? = null) {
        if (isProcessing) {
            Log.w(TAG, "Already processing a bookmark, ignoring request")
            scope.launch { ttsService.speakNow("Please wait, still processing previous bookmark") }
            return
        }

        isProcessing = true
        scope.launch { ttsService.speakNow("Processing bookmark") }

        scope.launch {
            try {
                // Load user profile for personalization
                val userProfile = userProfileStorage.getProfile()
                val hasProfile = userProfile.name.isNotBlank() || userProfile.interests.isNotEmpty()
                
                if (hasProfile) {
                    Log.d(TAG, "Using personalized profile for ${userProfile.name}")
                }

                // Step 1: Extract URL from screenshot
                Log.d(TAG, "Step 1: Extracting URL from screenshot...")
                val url = geminiService.extractUrlFromImage(bitmap)
                
                if (url == null) {
                    Log.e(TAG, "Failed to extract URL from screenshot")
                    ttsService.speakNow("Could not find a URL in the screenshot")
                    onComplete?.invoke(false)
                    return@launch
                }

                ttsService.speakNow("Found URL, fetching page content")

                // Step 2: Fetch webpage HTML
                Log.d(TAG, "Step 2: Fetching webpage HTML from $url...")
                val html = webFetcher.fetchHtml(url)
                
                if (html == null) {
                    Log.e(TAG, "Failed to fetch webpage content")
                    ttsService.speakNow("Could not fetch the webpage")
                    onComplete?.invoke(false)
                    return@launch
                }

                // Step 3: Summarize with Gemini (personalized)
                Log.d(TAG, "Step 3: Creating personalized 2-minute read...")
                val summary = geminiService.summarizeWebpage(
                    html = html, 
                    url = url,
                    userProfile = if (hasProfile) userProfile else null
                )
                
                if (summary == null) {
                    Log.e(TAG, "Failed to summarize webpage")
                    ttsService.speakNow("Could not summarize the webpage")
                    onComplete?.invoke(false)
                    return@launch
                }

                // Step 4: Generate TTS audio for the summary
                Log.d(TAG, "Step 4: Generating audio for bookmark...")
                val bookmarkId = UUID.randomUUID().toString()
                
                // Build the full text for TTS
                val greeting = if (userProfile.name.isNotBlank()) {
                    "${userProfile.name}, here's your bookmark: ${summary.title}. "
                } else {
                    "${summary.title}. "
                }
                val fullText = greeting + summary.summary
                
                val audioFile = ttsService.textToSpeech(
                    text = fullText,
                    speakingRate = 1.0f,
                    filename = "bookmark_$bookmarkId"
                )
                
                if (audioFile == null) {
                    Log.w(TAG, "Failed to generate TTS audio, saving bookmark without audio")
                }

                // Step 5: Save bookmark
                Log.d(TAG, "Step 5: Saving bookmark...")
                val bookmark = Bookmark(
                    id = bookmarkId,
                    url = url,
                    title = summary.title,
                    summary = summary.summary
                )
                
                bookmarkStorage.saveBookmark(bookmark)
                
                ttsService.speakNow("Bookmark saved: ${summary.title}")
                Log.d(TAG, "Bookmark saved successfully: ${bookmark.title}")
                onComplete?.invoke(true)

            } catch (e: Exception) {
                Log.e(TAG, "Error processing bookmark", e)
                ttsService.speakNow("Error saving bookmark")
                onComplete?.invoke(false)
            } finally {
                isProcessing = false
            }
        }
    }

    /**
     * Reads a bookmark at the specified index aloud.
     * Plays pre-generated audio if available, otherwise generates on-the-fly.
     * @param index Zero-based bookmark index
     */
    fun readBookmark(index: Int) {
        val bookmark = bookmarkStorage.getBookmarkAt(index)
        
        if (bookmark == null) {
            val count = bookmarkStorage.getBookmarkCount()
            scope.launch {
                if (count == 0) {
                    ttsService.speakNow("No bookmarks saved yet")
                } else {
                    ttsService.speakNow("Bookmark ${index + 1} not found. You have $count bookmark${if (count > 1) "s" else ""}")
                }
            }
            return
        }

        Log.d(TAG, "Reading bookmark $index: ${bookmark.title}")

        // Check if pre-generated audio exists
        val audioFile = ttsService.getAudioFile(bookmark.id)
        
        if (audioFile != null) {
            // Play cached audio
            Log.d(TAG, "Playing cached audio for bookmark: ${bookmark.id}")
            ttsService.playAudio(audioFile)
        } else {
            // Generate and play on-the-fly
            Log.d(TAG, "No cached audio, generating on-the-fly for: ${bookmark.id}")
            scope.launch {
                val userProfile = userProfileStorage.getProfile()
                val greeting = if (userProfile.name.isNotBlank()) {
                    "${userProfile.name}, here's bookmark ${index + 1}: ${bookmark.title}. "
                } else {
                    "Bookmark ${index + 1}: ${bookmark.title}. "
                }
                val fullText = greeting + bookmark.summary
                
                // Generate, save, and play
                val newAudioFile = ttsService.textToSpeech(
                    text = fullText,
                    speakingRate = 1.0f,
                    filename = "bookmark_${bookmark.id}"
                )
                
                if (newAudioFile != null) {
                    ttsService.playAudio(newAudioFile)
                } else {
                    ttsService.speakNow("Error playing bookmark")
                }
            }
        }
    }

    /**
     * Stops any currently playing audio.
     */
    fun stopReading() {
        ttsService.stopAudio()
    }

    /**
     * Gets the total number of saved bookmarks.
     */
    fun getBookmarkCount(): Int = bookmarkStorage.getBookmarkCount()

    /**
     * Updates the user profile for personalization.
     */
    fun updateUserProfile(profile: UserProfile) {
        userProfileStorage.saveProfile(profile)
        Log.d(TAG, "User profile updated: ${profile.name}")
    }

    /**
     * Gets the current user profile.
     */
    fun getUserProfile(): UserProfile = userProfileStorage.getProfile()

    companion object {
        private const val TAG = "BookmarkController"
    }
}
