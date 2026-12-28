package com.example.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import com.example.data.LanguagePreference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.max
import kotlin.math.min

private const val TAG = "SpeechToTextManager"

class SpeechToTextManager(context: Context) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _partialText = MutableStateFlow("")
    val partialText: StateFlow<String> = _partialText.asStateFlow()

    private val _rmsLevel = MutableStateFlow(0f)
    val rmsLevel: StateFlow<Float> = _rmsLevel.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private var onFinalResult: ((String) -> Unit)? = null
    private var onErrorCallback: ((String?) -> Unit)? = null

    fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(appContext)

    fun startListening(
        languagePreference: LanguagePreference,
        onResult: (String) -> Unit,
        onError: (String?) -> Unit = {}
    ) {
        mainHandler.post {
            if (!isAvailable()) {
                val msg = "Speech recognition is not available on this device."
                _errorMessage.value = msg
                onError(msg)
                return@post
            }

            stopInternal()
            _errorMessage.value = null
            _partialText.value = ""
            onFinalResult = onResult
            onErrorCallback = onError

            val speechRecognizer = SpeechRecognizer.createSpeechRecognizer(appContext)
            recognizer = speechRecognizer
            speechRecognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    _isListening.value = true
                }

                override fun onBeginningOfSpeech() {
                    _isListening.value = true
                }

                override fun onRmsChanged(rmsdB: Float) {
                    val normalized = ((rmsdB + 2f) / 12f)
                    _rmsLevel.value = min(1f, max(0f, normalized))
                }

                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() {
                    _rmsLevel.value = 0f
                }

                override fun onError(error: Int) {
                    _isListening.value = false
                    _rmsLevel.value = 0f
                    val msg = when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> null
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required."
                        SpeechRecognizer.ERROR_NETWORK,
                        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Network needed for speech recognition."
                        SpeechRecognizer.ERROR_AUDIO -> "Audio recording error."
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech engine busy. Try again."
                        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
                        SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> "Language pack unavailable."
                        else -> "Could not hear clearly. Please try again."
                    }
                    if (msg != null) {
                        Log.w(TAG, "SpeechRecognizer error=$error ($msg)")
                        _errorMessage.value = msg
                    }
                    val cb = onErrorCallback
                    onErrorCallback = null
                    onFinalResult = null
                    cb?.invoke(msg)
                }

                override fun onResults(results: Bundle?) {
                    _isListening.value = false
                    _rmsLevel.value = 0f
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val best = matches?.firstOrNull().orEmpty().trim()
                    _partialText.value = ""
                    val resultCb = onFinalResult
                    val errCb = onErrorCallback
                    onFinalResult = null
                    onErrorCallback = null
                    if (best.isNotEmpty()) {
                        resultCb?.invoke(best)
                    } else {
                        errCb?.invoke(null)
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        .orEmpty()
                    if (partial.isNotBlank()) {
                        _partialText.value = partial
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                // Default AUTO to Bangla (bn-BD) which also recognizes common English words cleanly
                val langTag = when (languagePreference) {
                    LanguagePreference.BANGLA, LanguagePreference.AUTO -> "bn-BD"
                    LanguagePreference.ENGLISH -> "en-US"
                }
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, langTag)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, langTag)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 900L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 750L)
            }

            runCatching {
                speechRecognizer.startListening(intent)
                _isListening.value = true
            }.onFailure { e ->
                Log.e(TAG, "Failed to start listening", e)
                _isListening.value = false
                val msg = e.localizedMessage ?: "Failed to start microphone."
                _errorMessage.value = msg
                onError(msg)
            }
        }
    }

    fun stopListening() {
        mainHandler.post { stopInternal() }
    }

    private fun stopInternal() {
        onFinalResult = null
        onErrorCallback = null
        _isListening.value = false
        _rmsLevel.value = 0f
        _partialText.value = ""
        runCatching {
            recognizer?.stopListening()
            recognizer?.cancel()
            recognizer?.destroy()
        }
        recognizer = null
    }

    fun clearError() {
        _errorMessage.value = null
    }

    fun shutdown() {
        stopListening()
    }
}
