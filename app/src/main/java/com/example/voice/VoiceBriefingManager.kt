package com.example.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice as AndroidVoice
import android.util.Base64
import android.util.Log
import android.util.LruCache
import com.example.data.CompanionPersona
import com.example.ui.theme.hasBangla
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.InlineDataPart
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.SpeechConfig
import com.google.firebase.ai.type.Voice as GeminiVoice
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.min

private const val TAG = "VoiceBriefingManager"
private const val TTS_MODEL_PRIMARY = "gemini-3.1-flash-tts-preview"
private const val TTS_MODEL_FALLBACK = "gemini-3.8-flash-tts"
private const val TTS_TIMEOUT_MS = 10_000L
private const val DEFAULT_SAMPLE_RATE = 24000
private const val MAX_CACHE_ENTRIES = 16

private data class SynthesizedAudio(
    val pcmBytes: ByteArray,
    val sampleRate: Int
)

/**
 * Dual-mode natural Voice Briefing manager:
 * 1. Primary: Gemini Neural HD TTS (via Firebase AI Logic or personal API key) with distinct
 *    human-like male and female voices per persona in both Bangla and English.
 * 2. Offline fallback: Android on-device TextToSpeech with distinct pitch/voice tuning.
 */
class VoiceBriefingManager(context: Context) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val okHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    private val audioCache = object : LruCache<String, SynthesizedAudio>(MAX_CACHE_ENTRIES) {}

    private var activeJob: Job? = null
    private var activeTrack: AudioTrack? = null
    private var onFinishedCallback: (() -> Unit)? = null

    private var fallbackTts: TextToSpeech? = null
    private var fallbackReady = false

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _isSynthesizing = MutableStateFlow(false)
    val isSynthesizing: StateFlow<Boolean> = _isSynthesizing.asStateFlow()

    private val _speakingMessageId = MutableStateFlow<Long?>(null)
    val speakingMessageId: StateFlow<Long?> = _speakingMessageId.asStateFlow()

    private val _audioAmplitude = MutableStateFlow(0f)
    val audioAmplitude: StateFlow<Float> = _audioAmplitude.asStateFlow()

    init {
        // Initialize on-device TTS lazily as offline emergency fallback only
        fallbackTts = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                fallbackReady = true
                fallbackTts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        _isSynthesizing.value = false
                        _isSpeaking.value = true
                    }

                    override fun onDone(utteranceId: String?) = finishSpeaking()

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) = finishSpeaking()

                    override fun onError(utteranceId: String?, errorCode: Int) = finishSpeaking()
                })
            }
        }
    }

    fun speak(
        text: String,
        persona: CompanionPersona,
        messageId: Long? = null,
        customApiKey: String = "",
        onFinished: (() -> Unit)? = null
    ) {
        val cleanText = stripMarkdownForSpeech(text)
        if (cleanText.isBlank()) {
            onFinished?.invoke()
            return
        }

        stop()
        onFinishedCallback = onFinished
        _speakingMessageId.value = messageId
        _isSynthesizing.value = true

        val cacheKey = "${persona.liveVoiceName}|$cleanText"
        activeJob = scope.launch {
            try {
                val cached = audioCache.get(cacheKey)
                val audio = cached ?: synthesizeViaGemini(
                    text = cleanText,
                    voiceName = persona.liveVoiceName,
                    customApiKey = customApiKey
                )?.also { audioCache.put(cacheKey, it) }

                if (!isActive) return@launch

                if (audio != null && audio.pcmBytes.isNotEmpty()) {
                    _isSynthesizing.value = false
                    _isSpeaking.value = true
                    playPcmAudio(audio)
                    finishSpeaking()
                } else {
                    Log.w(TAG, "Gemini Neural TTS returned no audio; falling back to device TTS")
                    withContext(Dispatchers.Main) {
                        if (isActive) {
                            speakWithDeviceFallback(cleanText, persona)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Gemini Neural TTS failed, using device fallback: ${e.localizedMessage}", e)
                withContext(Dispatchers.Main) {
                    if (isActive) {
                        speakWithDeviceFallback(cleanText, persona)
                    }
                }
            }
        }
    }

    @OptIn(PublicPreviewAPI::class)
    private suspend fun synthesizeViaGemini(
        text: String,
        voiceName: String,
        customApiKey: String
    ): SynthesizedAudio? {
        if (customApiKey.isNotBlank()) {
            val restPrimary = synthesizeViaRest(text, voiceName, customApiKey, TTS_MODEL_PRIMARY)
            if (restPrimary != null) return restPrimary
            return synthesizeViaRest(text, voiceName, customApiKey, TTS_MODEL_FALLBACK)
        }

        val modelsToTry = listOf(TTS_MODEL_PRIMARY, TTS_MODEL_FALLBACK)
        for (modelName in modelsToTry) {
            try {
                val result = withTimeout(TTS_TIMEOUT_MS) {
                    val ttsModel = Firebase.ai.generativeModel(
                        modelName = modelName,
                        generationConfig = generationConfig {
                            responseModalities = listOf(ResponseModality.AUDIO)
                            speechConfig = SpeechConfig(voice = GeminiVoice(voiceName))
                        }
                    )
                    val response = ttsModel.generateContent(text)
                    val audioPart = response.candidates
                        .firstOrNull()
                        ?.content
                        ?.parts
                        ?.filterIsInstance<InlineDataPart>()
                        ?.firstOrNull { it.inlineData.isNotEmpty() }

                    audioPart?.let { decodeAudioPayload(it.inlineData, it.mimeType) }
                }
                if (result != null) return result
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Firebase TTS model $modelName failed for voice=$voiceName: ${e.localizedMessage}")
            }
        }
        return null
    }

    private suspend fun synthesizeViaRest(
        text: String,
        voiceName: String,
        apiKey: String,
        modelName: String
    ): SynthesizedAudio? = withContext(Dispatchers.IO) {
        try {
            val payload = JSONObject().apply {
                put(
                    "contents",
                    JSONArray().put(
                        JSONObject().put(
                            "parts",
                            JSONArray().put(JSONObject().put("text", text))
                        )
                    )
                )
                put(
                    "generationConfig",
                    JSONObject().apply {
                        put("responseModalities", JSONArray().put("AUDIO"))
                        put(
                            "speechConfig",
                            JSONObject().put(
                                "voiceConfig",
                                JSONObject().put(
                                    "prebuiltVoiceConfig",
                                    JSONObject().put("voiceName", voiceName)
                                )
                            )
                        )
                    }
                )
            }

            val url = "https://generativelanguage.googleapis.com/v1beta/models/$modelName:generateContent?key=$apiKey"
            val request = Request.Builder()
                .url(url)
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.w(TAG, "REST TTS $modelName HTTP ${response.code}")
                    return@withContext null
                }
                val body = response.body?.string().orEmpty()
                val json = JSONObject(body)
                val parts = json.optJSONArray("candidates")
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts") ?: return@withContext null

                for (i in 0 until parts.length()) {
                    val inlineData = parts.optJSONObject(i)?.optJSONObject("inlineData") ?: continue
                    val dataStr = inlineData.optString("data")
                    val mime = inlineData.optString("mimeType", "audio/pcm;rate=24000")
                    if (dataStr.isNotEmpty()) {
                        val rawBytes = Base64.decode(dataStr, Base64.DEFAULT)
                        return@withContext decodeAudioPayload(rawBytes, mime)
                    }
                }
            }
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "REST TTS $modelName exception: ${e.localizedMessage}")
            null
        }
    }

    private fun decodeAudioPayload(bytes: ByteArray, mimeType: String?): SynthesizedAudio {
        var sampleRate = parseSampleRateFromMime(mimeType) ?: DEFAULT_SAMPLE_RATE
        var pcm = bytes

        // If Gemini returns a RIFF/WAVE container, extract its sample rate & skip header bytes
        if (bytes.size > 44 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte()
        ) {
            val wavRate = ByteBuffer.wrap(bytes, 24, 4).order(ByteOrder.LITTLE_ENDIAN).int
            if (wavRate in 8000..48000) {
                sampleRate = wavRate
            }
            // Locate "data" chunk offset safely
            var offset = 12
            while (offset + 8 < bytes.size) {
                val chunkId = String(bytes, offset, 4, Charsets.US_ASCII)
                val chunkSize = ByteBuffer.wrap(bytes, offset + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
                if (chunkId == "data" && offset + 8 <= bytes.size) {
                    val dataStart = offset + 8
                    val dataEnd = min(bytes.size, dataStart + chunkSize.coerceAtLeast(0))
                    pcm = bytes.copyOfRange(dataStart, dataEnd)
                    break
                }
                offset += 8 + chunkSize.coerceAtLeast(0)
            }
        }
        return SynthesizedAudio(pcmBytes = pcm, sampleRate = sampleRate)
    }

    private fun parseSampleRateFromMime(mimeType: String?): Int? {
        if (mimeType.isNullOrBlank()) return null
        val match = Regex("rate=(\\d+)").find(mimeType.lowercase())
        return match?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 8000..48000 }
    }

    private fun playPcmAudio(audio: SynthesizedAudio) {
        val sampleRate = audio.sampleRate
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(minBuf, 8192))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        activeTrack = track
        try {
            track.play()
            val chunkSize = 2400 // ~50ms chunks at 24kHz mono 16-bit for smooth amplitude animation
            var offset = 0
            val bytes = audio.pcmBytes
            while (offset < bytes.size && activeTrack === track) {
                val len = min(chunkSize, bytes.size - offset)
                val evenLen = len and 1.inv() // align to 16-bit PCM sample boundary
                if (evenLen <= 0) break
                _audioAmplitude.value = computeAmplitude(bytes, offset, evenLen)
                val written = track.write(bytes, offset, evenLen)
                if (written <= 0) break
                offset += written
            }
            // Wait briefly for tail buffer drain
            val totalDurationMs = (bytes.size.toLong() * 500L) / sampleRate
            if (totalDurationMs > 0) {
                Thread.sleep(min(220L, totalDurationMs / 8L + 80L))
            }
        } catch (e: Exception) {
            Log.w(TAG, "AudioTrack playback interrupted: ${e.localizedMessage}")
        } finally {
            runCatching {
                track.stop()
                track.release()
            }
            if (activeTrack === track) {
                activeTrack = null
            }
            _audioAmplitude.value = 0f
        }
    }

    private fun computeAmplitude(pcm: ByteArray, offset: Int, length: Int): Float {
        var peak = 0
        var i = offset
        val end = offset + length
        while (i + 1 < end) {
            val lo = pcm[i].toInt() and 0xFF
            val hi = pcm[i + 1].toInt()
            val sample = abs((hi shl 8) or lo)
            if (sample > peak) peak = sample
            i += 2
        }
        return min(1f, peak / 14000f)
    }

    private fun speakWithDeviceFallback(cleanText: String, persona: CompanionPersona) {
        val engine = fallbackTts
        if (!fallbackReady || engine == null) {
            finishSpeaking()
            return
        }
        _isSynthesizing.value = false
        val locale = pickBestLocale(engine, cleanText.hasBangla())
        engine.language = locale
        pickPreferredAndroidVoice(engine, locale, persona.preferFemaleVoice)?.let { voice ->
            runCatching { engine.voice = voice }
        }
        // Apply strong pitch separation so male/female stay distinct even offline
        engine.setPitch(persona.ttsPitch)
        engine.setSpeechRate(persona.ttsRate)

        val result = engine.speak(cleanText, TextToSpeech.QUEUE_FLUSH, null, UUID.randomUUID().toString())
        if (result == TextToSpeech.ERROR) {
            finishSpeaking()
        } else {
            _isSpeaking.value = true
        }
    }

    private fun finishSpeaking() {
        _isSynthesizing.value = false
        _isSpeaking.value = false
        _speakingMessageId.value = null
        _audioAmplitude.value = 0f
        val cb = onFinishedCallback
        onFinishedCallback = null
        if (cb != null) {
            mainHandler.post { cb.invoke() }
        }
    }

    fun stop() {
        onFinishedCallback = null
        activeJob?.cancel()
        activeJob = null
        val track = activeTrack
        activeTrack = null
        if (track != null) {
            runCatching {
                track.pause()
                track.flush()
                track.stop()
                track.release()
            }
        }
        runCatching { fallbackTts?.stop() }
        _isSynthesizing.value = false
        _isSpeaking.value = false
        _speakingMessageId.value = null
        _audioAmplitude.value = 0f
    }

    fun shutdown() {
        stop()
        scope.cancel()
        runCatching { fallbackTts?.shutdown() }
        fallbackTts = null
        fallbackReady = false
    }

    private fun pickBestLocale(engine: TextToSpeech, preferBangla: Boolean): Locale {
        if (preferBangla) {
            for (tag in listOf("bn-BD", "bn-IN", "bn")) {
                val loc = Locale.forLanguageTag(tag)
                if (isLocaleSupported(engine, loc)) return loc
            }
        }
        return if (isLocaleSupported(engine, Locale.US)) Locale.US else Locale.getDefault()
    }

    private fun isLocaleSupported(engine: TextToSpeech, locale: Locale): Boolean {
        return runCatching {
            val res = engine.isLanguageAvailable(locale)
            res == TextToSpeech.LANG_AVAILABLE ||
                res == TextToSpeech.LANG_COUNTRY_AVAILABLE ||
                res == TextToSpeech.LANG_COUNTRY_VAR_AVAILABLE
        }.getOrDefault(false)
    }

    private fun pickPreferredAndroidVoice(
        engine: TextToSpeech,
        locale: Locale,
        preferFemale: Boolean
    ): AndroidVoice? {
        val voices = runCatching { engine.voices }.getOrNull().orEmpty()
        val matching = voices.filter {
            it.locale.language.equals(locale.language, ignoreCase = true)
        }
        if (matching.isEmpty()) return null

        val ranked = matching.sortedBy { if (it.isNetworkConnectionRequired) 1 else 0 }
        val femaleHints = listOf("female", "woman", "sfg", "fis", "bna", "iob", "tpf", "ene", "end")
        val maleHints = listOf("male", "man", "bnb", "iom", "tpd", "sfb", "enc", "ena")

        return if (preferFemale) {
            ranked.firstOrNull { v ->
                val n = v.name.lowercase()
                femaleHints.any { it in n } && maleHints.none { n.contains("-$it") }
            } ?: ranked.firstOrNull()
        } else {
            ranked.firstOrNull { v ->
                val n = v.name.lowercase()
                maleHints.any { it in n }
            } ?: ranked.firstOrNull()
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
