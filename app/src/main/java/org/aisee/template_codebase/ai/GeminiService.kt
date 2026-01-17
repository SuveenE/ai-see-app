package org.aisee.template_codebase.ai

import android.graphics.Bitmap
import android.util.Log
import com.google.ai.client.generativeai.GenerativeModel
import com.google.ai.client.generativeai.type.content
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.aisee.template_codebase.BuildConfig
import org.aisee.template_codebase.bookmark.UserProfile

/**
 * Service for interacting with Gemini AI for URL extraction and content summarization.
 */
class GeminiService {

    private val model: GenerativeModel by lazy {
        GenerativeModel(
            modelName = MODEL_NAME,
            apiKey = BuildConfig.GEMINI_API_KEY
        )
    }

    /**
     * Extracts the URL from a browser screenshot using Gemini Vision.
     * @param bitmap Screenshot of the browser
     * @return Extracted URL or null if not found
     */
    suspend fun extractUrlFromImage(bitmap: Bitmap): String? = withContext(Dispatchers.IO) {
        try {
            Log.d(TAG, "Analyzing image: ${bitmap.width}x${bitmap.height}, config: ${bitmap.config}")
            
            // Save screenshot with timestamp (keep last 1 hour)
            saveScreenshotWithCleanup(bitmap)
            
            val prompt = """
                This is a screenshot. Find the website URL/web address visible in this image.
                
                Common locations to check:
                - Browser address bar (top of screen)
                - Chrome, Safari, Firefox, Edge URL bars
                - Any visible website address or link
                - Domain names like "google.com", "youtube.com", etc.
                
                Instructions:
                1. Look carefully at the entire image for any URL or web address
                2. Return ONLY the URL - no other text, no explanation
                3. If you see a partial URL like "example.com", return "https://example.com"
                4. If multiple URLs are visible, return the one in the address bar
                5. If you truly cannot find ANY URL or web address, return: NOT_FOUND
                
                What is the URL shown in this screenshot?
            """.trimIndent()

            val response = model.generateContent(
                content {
                    image(bitmap)
                    text(prompt)
                }
            )

            val rawResponse = response.text?.trim()
            Log.d(TAG, "Gemini raw response: $rawResponse")
            
            if (rawResponse.isNullOrBlank() || rawResponse.uppercase() == "NOT_FOUND") {
                Log.w(TAG, "Could not extract URL from image")
                return@withContext null
            }
            
            // Clean up the URL - remove any extra text/formatting
            val url = rawResponse
                .replace("URL:", "")
                .replace("url:", "")
                .trim()
                .lines()
                .firstOrNull { it.contains(".") }
                ?.trim()
            
            if (url.isNullOrBlank()) {
                Log.w(TAG, "No valid URL in response: $rawResponse")
                return@withContext null
            }
            
            // Ensure URL has protocol
            val finalUrl = if (!url.startsWith("http://") && !url.startsWith("https://")) {
                "https://$url"
            } else {
                url
            }
            
            Log.d(TAG, "Extracted URL: $finalUrl")
            finalUrl
        } catch (e: Exception) {
            Log.e(TAG, "Error extracting URL from image", e)
            null
        }
    }

    /**
     * Summarizes webpage content using Gemini with personalization.
     * Generates exactly 150 words (1 minute at 150 WPM).
     * 
     * @param html The HTML content of the webpage
     * @param url The URL of the webpage (for context)
     * @param userProfile Optional user profile for personalization
     * @return A summary with title and content, or null on error
     */
    suspend fun summarizeWebpage(
        html: String, 
        url: String,
        userProfile: UserProfile? = null
    ): WebpageSummary? = withContext(Dispatchers.IO) {
        try {
            val personalizationContext = userProfile?.toPromptContext() ?: ""
            
            val prompt = """
                You are creating a personalized audio read for someone to listen to.
                
                ${if (personalizationContext.isNotBlank()) personalizationContext + "\n" else ""}
                TASK:
                Create a personalized summary of the webpage content below.
                
                STRICT REQUIREMENTS:
                1. EXACTLY 150 words - no more, no less (this is critical for 1-minute audio at 150 WPM)
                2. Written in natural, spoken style suitable for text-to-speech
                3. ${if (userProfile != null) "Tailored to the reader's interests and profession where relevant" else "Engaging and informative"}
                4. Highlights the most important points
                5. Uses natural conversational flow
                ${if (userProfile?.name?.isNotBlank() == true) "6. May address the reader as ${userProfile.name}" else ""}
                
                Also provide a short title (max 8 words).
                
                Format your response EXACTLY like this:
                TITLE: [your title here]
                SUMMARY: [your EXACTLY 150-word personalized read here]
                
                Webpage URL: $url
                
                Webpage content:
                $html
            """.trimIndent()

            val response = model.generateContent(prompt)
            val text = response.text ?: return@withContext null

            // Parse the response
            val titleMatch = Regex("TITLE:\\s*(.+?)(?=\\nSUMMARY:|$)", RegexOption.DOT_MATCHES_ALL)
                .find(text)
            val summaryMatch = Regex("SUMMARY:\\s*(.+)", RegexOption.DOT_MATCHES_ALL)
                .find(text)

            val title = titleMatch?.groupValues?.get(1)?.trim() ?: "Untitled Bookmark"
            val summary = summaryMatch?.groupValues?.get(1)?.trim() ?: text.take(500)

            Log.d(TAG, "Generated personalized summary - Title: $title, Words: ${summary.split("\\s+".toRegex()).size}")
            WebpageSummary(title, summary)
        } catch (e: Exception) {
            Log.e(TAG, "Error summarizing webpage", e)
            null
        }
    }

    /**
     * Data class for webpage summary results.
     */
    data class WebpageSummary(
        val title: String,
        val summary: String
    )

    /**
     * Saves photo with timestamp and cleans up old photos (>1 hour).
     */
    private fun saveScreenshotWithCleanup(bitmap: Bitmap) {
        try {
            val photoDir = java.io.File("/sdcard/Pictures/AIsee_Photos")
            if (!photoDir.exists()) {
                photoDir.mkdirs()
            }

            // Clean up photos older than 1 hour
            val oneHourAgo = System.currentTimeMillis() - SCREENSHOT_RETENTION_MS
            photoDir.listFiles()?.forEach { file ->
                if (file.lastModified() < oneHourAgo) {
                    file.delete()
                    Log.d(TAG, "Deleted old photo: ${file.name}")
                }
            }

            // Save new photo with timestamp
            val timestamp = java.text.SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", java.util.Locale.US)
                .format(java.util.Date())
            val photoFile = java.io.File(photoDir, "photo_$timestamp.jpg")
            
            java.io.FileOutputStream(photoFile).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
            }
            
            Log.d(TAG, "Photo saved: ${photoFile.absolutePath}")
        } catch (e: Exception) {
            Log.w(TAG, "Could not save photo: ${e.message}")
        }
    }

    companion object {
        private const val TAG = "GeminiService"
        private const val MODEL_NAME = "gemini-3-flash-preview"
        private const val SCREENSHOT_RETENTION_MS = 60 * 60 * 1000L // 1 hour
    }
}
