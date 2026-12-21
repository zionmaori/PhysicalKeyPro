package com.zion.physicalkeypro

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * Voice typing with the phone's speech service (Google's on most phones), running inside the
 * keyboard so there's no switching to another keyboard and back.
 */
class VoiceInput(private val context: Context, private val listener: Listener) {

    interface Listener {
        fun onPartial(text: String)
        fun onFinal(text: String)
        fun onLevel(level: Float)          // 0..1
        fun onListening(listening: Boolean)
        fun onProblem(message: String)
    }

    private var recognizer: SpeechRecognizer? = null
    private var language = "he-IL"
    private var keepListening = false

    var active = false
        private set

    fun isAvailable() = SpeechRecognizer.isRecognitionAvailable(context)

    fun start(languageTag: String, continuous: Boolean) {
        cancel(notify = false)
        language = languageTag
        keepListening = continuous
        active = true
        listen()
    }

    /** Stop now. Whatever was heard so far is kept by the caller (it's already in the text box). */
    fun cancel(notify: Boolean = true) {
        val was = active
        active = false
        try { recognizer?.cancel() } catch (_: Throwable) {}
        if (notify && was) listener.onListening(false)
    }

    fun destroy() {
        cancel()
        try { recognizer?.destroy() } catch (_: Throwable) {}
        recognizer = null
    }

    private fun listen() {
        val r = recognizer ?: SpeechRecognizer.createSpeechRecognizer(context).also {
            it.setRecognitionListener(callbacks)
            recognizer = it
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        try {
            r.startListening(intent)
            listener.onListening(true)
        } catch (t: Throwable) {
            active = false
            listener.onListening(false)
            listener.onProblem("Voice typing couldn't start")
        }
    }

    private val callbacks = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) = listener.onLevel(((rmsdB + 2f) / 12f).coerceIn(0f, 1f))
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}

        override fun onPartialResults(partialResults: Bundle?) {
            first(partialResults)?.let { if (active) listener.onPartial(it) }
        }

        override fun onResults(results: Bundle?) {
            if (!active) return
            first(results)?.let { listener.onFinal(it) }
            if (keepListening && active) listen() else { active = false; listener.onListening(false) }
        }

        override fun onError(error: Int) {
            if (!active) return
            val quiet = error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
            if (quiet && keepListening) { listen(); return }
            active = false
            listener.onListening(false)
            when (error) {
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {}
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> listener.onProblem("Allow the microphone in PhysicalKeyPro settings")
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                    listener.onProblem("No connection. Download the language offline in Google settings")
                SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
                    listener.onProblem("This language isn't available for voice typing")
                else -> listener.onProblem("Voice typing stopped (error $error)")
            }
        }
    }

    private fun first(b: Bundle?): String? =
        b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }

    companion object {
        /** Turns spoken punctuation words into marks: "comma" → ",", "נקודה" → ".". */
        fun punctuate(text: String): String {
            var s = " $text "
            val map = listOf(
                "question mark" to "?", "exclamation mark" to "!", "full stop" to ".", "period" to ".",
                "comma" to ",", "new line" to "\n", "colon" to ":",
                "סימן שאלה" to "?", "סימן קריאה" to "!", "נקודתיים" to ":", "נקודה" to ".", "פסיק" to ",", "שורה חדשה" to "\n",
            )
            for ((word, mark) in map) {
                s = s.replace(Regex("\\s+" + Regex.escape(word) + "(?=\\s)", RegexOption.IGNORE_CASE), mark)
            }
            return s.trim(' ')
        }
    }
}
