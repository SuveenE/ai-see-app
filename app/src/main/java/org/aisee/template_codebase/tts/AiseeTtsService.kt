package org.aisee.template_codebase.tts

import android.content.Context
import android.media.MediaPlayer
import android.util.Log
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

/**
 * TTS Service that uses the AIsee API to convert text to speech.
 * Saves audio files for later playback.
 */
class AiseeTtsService(private val context: Context) {

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()
    }

    private val gson = Gson()
    private var mediaPlayer: MediaPlayer? = null
    private var listener: TtsListener? = null

    private val audioDir: File
        get() = File(context.filesDir, AUDIO_DIR).also { 
            if (!it.exists()) it.mkdirs() 
        }

    /**
     * Converts text to speech and saves the audio file.
     * @param text The text to convert
     * @param speakingRate Speed of speech (default 1.0)
     * @param filename Optional filename to save as (without extension)
     * @return The saved audio file, or null on error
     */
    suspend fun textToSpeech(
        text: String,
        speakingRate: Float = 1.0f,
        filename: String? = null
    ): File? = withContext(Dispatchers.IO) {
        try {
            val requestBody = TtsRequest(text, speakingRate)
            val jsonBody = gson.toJson(requestBody)

            val request = Request.Builder()
                .url(API_ENDPOINT)
                .header("accept", "application/json")
                .post(jsonBody.toRequestBody("application/json".toMediaType()))
                .build()

            Log.d(TAG, "Requesting TTS for ${text.take(50)}...")

            val response = client.newCall(request).execute()

            if (!response.isSuccessful) {
                Log.e(TAG, "TTS API error: ${response.code}")
                return@withContext null
            }

            val contentType = response.header("Content-Type")
            Log.d(TAG, "Response Content-Type: $contentType")

            val responseBody = response.body?.string()
            if (responseBody.isNullOrEmpty()) {
                Log.e(TAG, "Empty response body")
                return@withContext null
            }

            Log.d(TAG, "Response length: ${responseBody.length}, preview: ${responseBody.take(100)}")

            // Parse JSON response to extract voice_response field
            val ttsResponse = try {
                gson.fromJson(responseBody, TtsResponse::class.java)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to parse TTS response JSON", e)
                return@withContext null
            }

            if (ttsResponse.voice_response.isNullOrEmpty()) {
                Log.e(TAG, "No voice_response in API response")
                return@withContext null
            }

            // Decode base64 to bytes
            val audioBytes = try {
                android.util.Base64.decode(ttsResponse.voice_response, android.util.Base64.DEFAULT)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to decode base64 audio", e)
                return@withContext null
            }

            if (audioBytes.isEmpty()) {
                Log.e(TAG, "Empty audio after decoding")
                return@withContext null
            }

            // Detect audio format from magic bytes
            val extension = detectAudioFormat(audioBytes)
            Log.d(TAG, "Detected audio format: $extension")

            // Save to file
            val audioFilename = filename ?: "tts_${System.currentTimeMillis()}"
            val audioFile = File(audioDir, "$audioFilename.$extension")
            
            FileOutputStream(audioFile).use { fos ->
                fos.write(audioBytes)
            }

            Log.d(TAG, "Audio saved: ${audioFile.absolutePath} (${audioBytes.size} bytes)")
            audioFile

        } catch (e: Exception) {
            Log.e(TAG, "Error in text-to-speech", e)
            null
        }
    }

    /**
     * Detects audio format from magic bytes.
     */
    private fun detectAudioFormat(bytes: ByteArray): String {
        if (bytes.size < 4) return "wav"
        
        // Check magic bytes
        return when {
            // MP3: starts with ID3 or 0xFF 0xFB
            bytes[0] == 'I'.code.toByte() && bytes[1] == 'D'.code.toByte() && bytes[2] == '3'.code.toByte() -> "mp3"
            bytes[0] == 0xFF.toByte() && (bytes[1].toInt() and 0xE0) == 0xE0 -> "mp3"
            // WAV: starts with RIFF
            bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() && bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() -> "wav"
            // OGG: starts with OggS
            bytes[0] == 'O'.code.toByte() && bytes[1] == 'g'.code.toByte() && bytes[2] == 'g'.code.toByte() && bytes[3] == 'S'.code.toByte() -> "ogg"
            // FLAC: starts with fLaC
            bytes[0] == 'f'.code.toByte() && bytes[1] == 'L'.code.toByte() && bytes[2] == 'a'.code.toByte() && bytes[3] == 'C'.code.toByte() -> "flac"
            else -> "wav" // Default to wav
        }
    }

    /**
     * Plays an audio file.
     * @param audioFile The audio file to play
     */
    fun playAudio(audioFile: File) {
        try {
            stopAudio()

            mediaPlayer = MediaPlayer().apply {
                setDataSource(audioFile.absolutePath)
                setOnPreparedListener { 
                    it.start()
                    listener?.onSpeakStart()
                    Log.d(TAG, "Playing audio: ${audioFile.name}")
                }
                setOnCompletionListener {
                    listener?.onSpeakComplete()
                    Log.d(TAG, "Audio playback complete")
                }
                setOnErrorListener { _, what, extra ->
                    Log.e(TAG, "MediaPlayer error: what=$what, extra=$extra")
                    listener?.onSpeakError()
                    true
                }
                prepareAsync()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error playing audio", e)
            listener?.onSpeakError()
        }
    }

    /**
     * Converts text to speech and plays it immediately.
     * @param text The text to speak
     * @param speakingRate Speed of speech (default 1.0)
     */
    suspend fun speakNow(text: String, speakingRate: Float = 1.0f) {
        val audioFile = textToSpeech(text, speakingRate)
        if (audioFile != null) {
            withContext(Dispatchers.Main) {
                playAudio(audioFile)
            }
        } else {
            listener?.onSpeakError()
        }
    }

    /**
     * Stops any currently playing audio.
     */
    fun stopAudio() {
        try {
            mediaPlayer?.apply {
                if (isPlaying) stop()
                release()
            }
            mediaPlayer = null
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping audio", e)
        }
    }

    /**
     * Checks if audio is currently playing.
     */
    fun isPlaying(): Boolean = mediaPlayer?.isPlaying == true

    /**
     * Sets a listener for TTS events.
     */
    fun setListener(listener: TtsListener?) {
        this.listener = listener
    }

    /**
     * Gets the audio file for a bookmark by ID.
     * Checks for multiple audio formats.
     */
    fun getAudioFile(bookmarkId: String): File? {
        val extensions = listOf("wav", "mp3", "ogg", "flac")
        for (ext in extensions) {
            val file = File(audioDir, "bookmark_$bookmarkId.$ext")
            if (file.exists()) return file
        }
        return null
    }

    /**
     * Deletes all cached audio files.
     */
    fun clearAudioCache() {
        audioDir.listFiles()?.forEach { it.delete() }
        Log.d(TAG, "Audio cache cleared")
    }

    /**
     * Releases resources.
     */
    fun shutdown() {
        stopAudio()
    }

    /**
     * Request body for the TTS API.
     */
    private data class TtsRequest(
        val text: String,
        val speaking_rate: Float
    )

    /**
     * Response from the TTS API.
     */
    private data class TtsResponse(
        val voice_response: String?
    )

    /**
     * Listener interface for TTS events.
     */
    interface TtsListener {
        fun onSpeakStart() {}
        fun onSpeakComplete() {}
        fun onSpeakError() {}
    }

    companion object {
        private const val TAG = "AiseeTtsService"
        private const val API_ENDPOINT = "http://api.aisee.ai/text-to-speech"
        private const val TIMEOUT_SECONDS = 60L
        private const val AUDIO_DIR = "tts_audio"
    }
}

