package com.example.voice

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import com.example.data.CompanionPersona
import com.example.ui.theme.hasBangla
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

private const val TAG = "VoiceBriefingManager"

class VoiceBriefingManager(context: Context) {
    private val appContext = context.applicationContext
    private var tts: TextToSpeech? = null
    private var isReady = false

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _speakingMessageId = MutableStateFlow<Long?>(null)
    val speakingMessageId: StateFlow<Long?> = _speakingMessageId.asStateFlow()

    private var onFinishedCallback: (() -> Unit)? = null

    init {
        tts = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                isReady = true
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        _isSpeaking.value = true
                    }

                    override fun onDone(utteranceId: String?) {
                        _isSpeaking.value = false
                        _speakingMessageId.value = null
                        val cb = onFinishedCallback
                        onFinishedCallback = null
                        cb?.invoke()
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        _isSpeaking.value = false
                        _speakingMessageId.value = null
                        val cb = onFinishedCallback
                        onFinishedCallback = null
                        cb?.invoke()
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        _isSpeaking.value = false
                        _speakingMessageId.value = null
                        val cb = onFinishedCallback
                        onFinishedCallback = null
                        cb?.invoke()
                    }
                })
            } else {
                Log.w(TAG, "TextToSpeech init failed with status=$status")
            }
        }
    }

    fun speak(
        text: String,
        persona: CompanionPersona,
        messageId: Long? = null,
        onFinished: (() -> Unit)? = null
    ) {
        val engine = tts
        if (!isReady || engine == null) {
            Log.w(TAG, "TTS not ready yet")
            onFinished?.invoke()
            return
        }

        val cleanText = stripMarkdownForSpeech(text)
        if (cleanText.isBlank()) {
            onFinished?.invoke()
            return
        }

        stop()
        onFinishedCallback = onFinished
        _speakingMessageId.value = messageId

        val locale = pickBestLocale(engine, cleanText.hasBangla())
        engine.language = locale
        pickPreferredVoice(engine, locale, persona.preferFemaleVoice)?.let { voice ->
            runCatching { engine.voice = voice }
        }
        engine.setPitch(persona.ttsPitch)
        engine.setSpeechRate(persona.ttsRate)

        val utteranceId = UUID.randomUUID().toString()
        val result = engine.speak(cleanText, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        if (result == TextToSpeech.ERROR) {
            _isSpeaking.value = false
            _speakingMessageId.value = null
            onFinishedCallback = null
            onFinished?.invoke()
        } else {
            _isSpeaking.value = true
        }
    }

    fun stop() {
        onFinishedCallback = null
        runCatching { tts?.stop() }
        _isSpeaking.value = false
        _speakingMessageId.value = null
    }

    fun shutdown() {
        stop()
        runCatching { tts?.shutdown() }
        tts = null
        isReady = false
    }

    private fun pickBestLocale(engine: TextToSpeech, preferBangla: Boolean): Locale {
        if (preferBangla) {
            val bdLocale = Locale.forLanguageTag("bn-BD")
            if (isLocaleSupported(engine, bdLocale)) return bdLocale
            val inLocale = Locale.forLanguageTag("bn-IN")
            if (isLocaleSupported(engine, inLocale)) return inLocale
            val genericBn = Locale.forLanguageTag("bn")
            if (isLocaleSupported(engine, genericBn)) return genericBn
        }
        val enUs = Locale.US
        if (isLocaleSupported(engine, enUs)) return enUs
        return Locale.getDefault()
    }

    private fun isLocaleSupported(engine: TextToSpeech, locale: Locale): Boolean {
        return runCatching {
            val res = engine.isLanguageAvailable(locale)
            res == TextToSpeech.LANG_AVAILABLE ||
                res == TextToSpeech.LANG_COUNTRY_AVAILABLE ||
                res == TextToSpeech.LANG_COUNTRY_VAR_AVAILABLE
        }.getOrDefault(false)
    }

    private fun pickPreferredVoice(
        engine: TextToSpeech,
        locale: Locale,
        preferFemale: Boolean
    ): Voice? {
        val voices = runCatching { engine.voices }.getOrNull().orEmpty()
        val matchingLocale = voices.filter { voice ->
            voice.locale.language.equals(locale.language, ignoreCase = true)
        }
        if (matchingLocale.isEmpty()) return null

        val offlinePreferred = matchingLocale.sortedBy { if (it.isNetworkConnectionRequired) 1 else 0 }
        val femaleHints = listOf("female", "woman", "sfg", "fis", "bna", "iob", "tpf", "ene", "end")
        val maleHints = listOf("male", "man", "bnb", "iom", "tpd", "sfb")

        return if (preferFemale) {
            offlinePreferred.firstOrNull { v ->
                val name = v.name.lowercase()
                femaleHints.any { it in name } && maleHints.none { name.contains("-$it") }
            } ?: offlinePreferred.firstOrNull()
        } else {
            offlinePreferred.firstOrNull { v ->
                val name = v.name.lowercase()
                maleHints.any { it in name }
            } ?: offlinePreferred.firstOrNull()
        }
    }

    private fun stripMarkdownForSpeech(raw: String): String {
        return raw
            .replace(Regex("```[\\s\\S]*?```"), " code example omitted. ")
            .replace(Regex("`([^`]*)`"), "$1")
            .replace(Regex("\\*\\*([^*]+)\\*\\*"), "$1")
            .replace(Regex("\\*([^*]+)\\*"), "$1")
            .replace(Regex("^#{1,6}\\s+", RegexOption.MULTILINE), "")
            .replace(Regex("^[-*]\\s+", RegexOption.MULTILINE), "")
            .replace(Regex("\\[([^\\]]+)]\\([^)]+\\)"), "$1")
            .replace(Regex("[*_~>]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
