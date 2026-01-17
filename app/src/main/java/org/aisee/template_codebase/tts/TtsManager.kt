package org.aisee.template_codebase.tts

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.util.Locale
import java.util.UUID

/**
 * Manager for Android Text-to-Speech functionality.
 */
class TtsManager(context: Context) : TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = null
    private var isInitialized = false
    private var pendingText: String? = null
    private var listener: TtsListener? = null

    init {
        tts = TextToSpeech(context.applicationContext, this)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val result = tts?.setLanguage(Locale.US)
            
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                Log.e(TAG, "Language not supported")
            } else {
                isInitialized = true
                Log.d(TAG, "TTS initialized successfully")
                
                // Set up progress listener
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        Log.d(TAG, "TTS started: $utteranceId")
                        listener?.onSpeakStart()
                    }

                    override fun onDone(utteranceId: String?) {
                        Log.d(TAG, "TTS completed: $utteranceId")
                        listener?.onSpeakComplete()
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        Log.e(TAG, "TTS error: $utteranceId")
                        listener?.onSpeakError()
                    }
                })

                // Speak any pending text
                pendingText?.let {
                    speak(it)
                    pendingText = null
                }
            }
        } else {
            Log.e(TAG, "TTS initialization failed with status: $status")
        }
    }

    /**
     * Speaks the given text.
     * @param text The text to speak
     * @param flush If true, stops any current speech and speaks immediately
     */
    fun speak(text: String, flush: Boolean = true) {
        if (!isInitialized) {
            Log.d(TAG, "TTS not initialized yet, queuing text")
            pendingText = text
            return
        }

        val utteranceId = UUID.randomUUID().toString()
        val queueMode = if (flush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        
        tts?.speak(text, queueMode, null, utteranceId)
        Log.d(TAG, "Speaking: ${text.take(50)}...")
    }

    /**
     * Stops any current speech.
     */
    fun stop() {
        tts?.stop()
        Log.d(TAG, "TTS stopped")
    }

    /**
     * Checks if TTS is currently speaking.
     */
    fun isSpeaking(): Boolean = tts?.isSpeaking == true

    /**
     * Sets speech rate (0.5 = half speed, 1.0 = normal, 2.0 = double speed).
     */
    fun setSpeechRate(rate: Float) {
        tts?.setSpeechRate(rate)
    }

    /**
     * Sets speech pitch (0.5 = low, 1.0 = normal, 2.0 = high).
     */
    fun setPitch(pitch: Float) {
        tts?.setPitch(pitch)
    }

    /**
     * Sets a listener for TTS events.
     */
    fun setListener(listener: TtsListener?) {
        this.listener = listener
    }

    /**
     * Releases TTS resources. Call when done using TTS.
     */
    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
        tts = null
        isInitialized = false
        Log.d(TAG, "TTS shutdown")
    }

    /**
     * Listener interface for TTS events.
     */
    interface TtsListener {
        fun onSpeakStart() {}
        fun onSpeakComplete() {}
        fun onSpeakError() {}
    }

    companion object {
        private const val TAG = "TtsManager"
    }
}

