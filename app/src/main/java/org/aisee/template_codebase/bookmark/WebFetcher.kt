package org.aisee.template_codebase.bookmark

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Fetches webpage HTML content from URLs.
 */
class WebFetcher {

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    /**
     * Fetches the HTML content of a webpage.
     * @param url The URL to fetch
     * @return The HTML content as a string, or null on error
     */
    suspend fun fetchHtml(url: String): String? = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "en-US,en;q=0.5")
                .build()

            val response = client.newCall(request).execute()
            
            if (!response.isSuccessful) {
                Log.w(TAG, "Failed to fetch URL: $url, code: ${response.code}")
                return@withContext null
            }

            val body = response.body?.string()
            
            if (body.isNullOrBlank()) {
                Log.w(TAG, "Empty response body for URL: $url")
                return@withContext null
            }

            // Limit content size to avoid overwhelming Gemini
            val limitedBody = if (body.length > MAX_CONTENT_LENGTH) {
                Log.d(TAG, "Truncating content from ${body.length} to $MAX_CONTENT_LENGTH chars")
                body.take(MAX_CONTENT_LENGTH)
            } else {
                body
            }

            Log.d(TAG, "Successfully fetched ${limitedBody.length} chars from $url")
            limitedBody
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching URL: $url", e)
            null
        }
    }

    companion object {
        private const val TAG = "WebFetcher"
        private const val TIMEOUT_SECONDS = 30L
        private const val MAX_CONTENT_LENGTH = 50_000 // Limit for Gemini context
        private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
    }
}

