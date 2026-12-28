package com.example.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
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
import com.google.firebase.FirebaseApp
import com.google.firebase.ai.GenerativeModel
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
import kotlinx.coroutines.delay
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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.min

private const val TAG = "VoiceBriefingManager"
private val TTS_MODELS = listOf(
    "gemini-3.8-flash-tts",
    "gemini-3.1-flash-tts-preview",
    "gemini-3.8-flash-lite-tts"
)
private const val PER_MODEL_TIMEOUT_MS = 10_000L
private const val DEFAULT_SAMPLE_RATE = 24000
private const val MAX_CACHE_ENTRIES = 24

private data class SynthesizedAudio(
    val pcmBytes: ByteArray,
    val sampleRate: Int
)

private data class TtsRoute(
    val modelName: String,
    val includeLanguageCode: Boolean
)

/**
 * Natural Gemini Neural HD Voice Briefing manager:
 * - Tries `gemini-3.8-flash-tts`, `gemini-3.1-flash-tts-preview`, and `gemini-3.8-flash-lite-tts`
 *   with each character's unique prebuilt voice (Sulafat / Charon / Orus / Fenrir).
 * - Remembers the winning model/config route so subsequent replies synthesize instantly.
 * - Falls back to natural-pitch Android TTS only if all Gemini Neural HD routes fail, and surfaces
 *   a clear notice so silent fallback never surprises the user.
 */
class VoiceBriefingManager(context: Context) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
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
    private val firebaseTtsModels = ConcurrentHashMap<String, GenerativeModel>()

    @Volatile
    private var preferredRoute: TtsRoute? = null

    private var activeJob: Job? = null
    private var activeTrack: AudioTrack? = null
    private var onFinishedCallback: (() -> Unit)? = null
    private var focusRequest: AudioFocusRequest? = null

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

    private val _voiceNotice = MutableStateFlow<String?>(null)
    val voiceNotice: StateFlow<String?> = _voiceNotice.asStateFlow()

    private val _usingNeuralVoice = MutableStateFlow(true)
    val usingNeuralVoice: StateFlow<Boolean> = _usingNeuralVoice.asStateFlow()

    init {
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
            } else {
                Log.w(TAG, "Device fallback TextToSpeech init failed with status=$status")
            }
        }
    }

    fun clearVoiceNotice() {
        _voiceNotice.value = null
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
            mainHandler.post { onFinished?.invoke() }
            return
        }

        val vol = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: -1
        if (vol == 0) {
            _voiceNotice.value = "ফোনের মিডিয়া ভলিউম বন্ধ আছে — সাউন্ড বাড়িয়ে নিন।"
        }

        stop()
        onFinishedCallback = onFinished
        _speakingMessageId.value = messageId
        _isSynthesizing.value = true

        val langCode = if (cleanText.hasBangla()) "bn-BD" else "en-US"
        val cacheKey = "${persona.liveVoiceName}|$langCode|$cleanText"
        activeJob = scope.launch {
            var lastFailure: String? = null
            try {
                val cached = audioCache.get(cacheKey)
                val audio = cached ?: synthesizeViaGemini(
                    text = cleanText,
                    voiceName = persona.liveVoiceName,
                    langCode = langCode,
                    customApiKey = customApiKey,
                    onLastError = { lastFailure = it }
                )?.also { audioCache.put(cacheKey, it) }

                if (!isActive) return@launch

                if (audio != null && audio.pcmBytes.isNotEmpty()) {
                    Log.d(
                        TAG,
                        "Playing Gemini Neural HD (${persona.liveVoiceName}): ${audio.pcmBytes.size} bytes @ ${audio.sampleRate}Hz"
                    )
                    _usingNeuralVoice.value = true
                    _isSynthesizing.value = false
                    _isSpeaking.value = true
                    playPcmAudio(audio)
                    if (isActive) {
                        finishSpeaking()
                    }
                } else {
                    Log.w(TAG, "All Gemini Neural TTS models failed (last=$lastFailure); using device fallback")
                    _usingNeuralVoice.value = false
                    val shortErr = lastFailure?.take(95)?.let { " ($it)" }.orEmpty()
                    _voiceNotice.value = if (lastFailure?.startsWith("MISSING_FIREBASE") == true) {
                        "এই APK-তে Firebase সেটআপ নেই — Settings-এ আপনার Gemini API Key বসিয়ে Save করুন।"
                    } else {
                        "HD কণ্ঠ চালু হয়নি$shortErr — অস্থায়ীভাবে ফোনের ভয়েস বাজছে।"
                    }
                    withContext(Dispatchers.Main) {
                        if (isActive) {
                            speakWithDeviceFallback(cleanText, persona)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Voice synthesis error: ${e.localizedMessage}", e)
                _usingNeuralVoice.value = false
                withContext(Dispatchers.Main) {
                    if (isActive) {
                        speakWithDeviceFallback(cleanText, persona)
                    }
                }
            }
        }
    }

    @OptIn(PublicPreviewAPI::class)
    private fun getOrCreateFirebaseTtsModel(
        modelName: String,
        voiceName: String,
        langCode: String?
    ): GenerativeModel {
        val key = "$modelName|$voiceName|${langCode.orEmpty()}"
        return firebaseTtsModels.getOrPut(key) {
            val speechCfg = if (!langCode.isNullOrBlank()) {
                SpeechConfig(voice = GeminiVoice(voiceName), languageCode = langCode)
            } else {
                SpeechConfig(voice = GeminiVoice(voiceName))
            }
            Firebase.ai.generativeModel(
                modelName = modelName,
                generationConfig = generationConfig {
                    responseModalities = listOf(ResponseModality.AUDIO)
                    speechConfig = speechCfg
                }
            )
        }
    }

    private fun isFirebaseInitialized(): Boolean =
        runCatching { FirebaseApp.getApps(appContext).isNotEmpty() }.getOrDefault(false)

    private suspend fun synthesizeViaGemini(
        text: String,
        voiceName: String,
        langCode: String,
        customApiKey: String,
        onLastError: (String) -> Unit
    ): SynthesizedAudio? {
        val routes = buildRouteOrder()

        if (customApiKey.isNotBlank()) {
            for (route in routes) {
                val res = synthesizeViaRest(
                    text = text,
                    voiceName = voiceName,
                    langCode = if (route.includeLanguageCode) langCode else null,
                    apiKey = customApiKey,
                    modelName = route.modelName,
                    onLastError = onLastError
                )
                if (res != null) {
                    preferredRoute = route
                    return res
                }
            }
            // Do NOT fall through to Firebase.ai when the user explicitly configured a personal API key
            return null
        }

        if (!isFirebaseInitialized()) {
            Log.w(TAG, "FirebaseApp is not initialized in this APK build (missing google-services.json?)")
            onLastError("MISSING_FIREBASE")
            return null
        }

        for (route in routes) {
            try {
                val result = withTimeout(PER_MODEL_TIMEOUT_MS) {
                    val ttsModel = getOrCreateFirebaseTtsModel(
                        modelName = route.modelName,
                        voiceName = voiceName,
                        langCode = if (route.includeLanguageCode) langCode else null
                    )
                    val response = ttsModel.generateContent(text)
                    val audioPart = response.candidates
                        .firstOrNull()
                        ?.content
                        ?.parts
                        ?.filterIsInstance<InlineDataPart>()
                        ?.firstOrNull { it.inlineData.isNotEmpty() }

                    if (audioPart == null) {
                        Log.w(TAG, "Empty audio inlineData from ${route.modelName} (lang=${route.includeLanguageCode})")
                        onLastError("Empty audio from ${route.modelName}")
                        null
                    } else {
                        decodeAudioPayload(audioPart.inlineData, audioPart.mimeType)
                    }
                }
                if (result != null && result.pcmBytes.isNotEmpty()) {
                    preferredRoute = route
                    Log.d(TAG, "Gemini TTS route succeeded: model=${route.modelName}, lang=${route.includeLanguageCode}")
                    return result
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.message ?: e.javaClass.simpleName
                Log.w(TAG, "Firebase TTS failed on ${route.modelName} (lang=${route.includeLanguageCode}): $msg")
                onLastError(msg)
                val lower = msg.lowercase()
                if ("403" in lower || "app check" in lower || "permission_denied" in lower) {
                    break
                }
            }
        }
        return null
    }

    private fun buildRouteOrder(): List<TtsRoute> {
        val all = buildList {
            for (model in TTS_MODELS) {
                add(TtsRoute(model, includeLanguageCode = true))
                add(TtsRoute(model, includeLanguageCode = false))
            }
        }
        val winner = preferredRoute ?: return all
        return listOf(winner) + all.filter { it != winner }
    }

    private suspend fun synthesizeViaRest(
        text: String,
        voiceName: String,
        langCode: String?,
        apiKey: String,
        modelName: String,
        onLastError: (String) -> Unit
    ): SynthesizedAudio? = withContext(Dispatchers.IO) {
        try {
            val speechConfigJson = JSONObject().apply {
                put(
                    "voiceConfig",
                    JSONObject().put(
                        "prebuiltVoiceConfig",
                        JSONObject().put("voiceName", voiceName)
                    )
                )
                if (!langCode.isNullOrBlank()) {
                    put("languageCode", langCode)
                }
            }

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
                        put("speechConfig", speechConfigJson)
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
                    val errBody = response.body?.string().orEmpty()
                    val parsedMsg = runCatching {
                        JSONObject(errBody).getJSONObject("error").getString("message")
                    }.getOrNull()
                    val err = parsedMsg ?: "HTTP ${response.code} on $modelName"
                    Log.w(TAG, "REST TTS failed: $err")
                    onLastError(err)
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
            val msg = e.localizedMessage ?: e.javaClass.simpleName
            Log.w(TAG, "REST TTS $modelName exception: $msg")
            onLastError(msg)
            null
        }
    }

    private fun decodeAudioPayload(bytes: ByteArray, mimeType: String?): SynthesizedAudio {
        var sampleRate = parseSampleRateFromMime(mimeType) ?: DEFAULT_SAMPLE_RATE
        var pcm = bytes

        // Handle RIFF/WAVE containers safely — including streaming headers with chunkSize == 0 or 0xFFFFFFFF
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
            var offset = 12
            var foundData = false
            while (offset + 8 <= bytes.size) {
                val chunkId = String(bytes, offset, 4, Charsets.US_ASCII)
                val chunkSize = ByteBuffer.wrap(bytes, offset + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
                if (chunkId == "data") {
                    val dataStart = offset + 8
                    val dataEnd = if (chunkSize > 0 && dataStart.toLong() + chunkSize <= bytes.size) {
                        dataStart + chunkSize
                    } else {
                        bytes.size
                    }
                    if (dataEnd > dataStart) {
                        pcm = bytes.copyOfRange(dataStart, dataEnd)
                        foundData = true
                    }
                    break
                }
                if (chunkSize <= 0) break
                val next = offset.toLong() + 8L + chunkSize.toLong()
                if (next >= bytes.size) break
                offset = next.toInt()
            }
            if (!foundData && bytes.size > 44) {
                pcm = bytes.copyOfRange(44, bytes.size)
            }
        }
        return SynthesizedAudio(pcmBytes = pcm, sampleRate = sampleRate)
    }

    private fun parseSampleRateFromMime(mimeType: String?): Int? {
        if (mimeType.isNullOrBlank()) return null
        val match = Regex("rate=(\\d+)").find(mimeType.lowercase())
        return match?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 8000..48000 }
    }

    private suspend fun playPcmAudio(audio: SynthesizedAudio) {
        val sampleRate = audio.sampleRate
        val bytes = audio.pcmBytes
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        requestAudioFocus()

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
            .setBufferSizeInBytes(maxOf(minBuf * 2, 16384))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        activeTrack = track
        try {
            track.play()
            val chunkSize = 2400 // ~50ms chunks at 24kHz mono 16-bit
            var offset = 0
            while (offset < bytes.size && activeTrack === track) {
                val len = min(chunkSize, bytes.size - offset)
                val evenLen = len and 1.inv()
                if (evenLen <= 0) break
                _audioAmplitude.value = computeAmplitude(bytes, offset, evenLen)
                val written = track.write(bytes, offset, evenLen)
                if (written <= 0) {
                    Log.w(TAG, "AudioTrack.write returned $written")
                    break
                }
                offset += written
            }

            val totalFrames = bytes.size / 2
            var waitedMs = 0L
            while (activeTrack === track && waitedMs < 1500L) {
                val head = runCatching { track.playbackHeadPosition }.getOrDefault(totalFrames)
                if (head >= totalFrames) break
                delay(40)
                waitedMs += 40
            }
        } catch (e: CancellationException) {
            throw e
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
            abandonAudioFocus()
            _audioAmplitude.value = 0f
        }
    }

    private fun requestAudioFocus() {
        val am = audioManager ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .build()
                focusRequest = req
                am.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            }
        }
    }

    private fun abandonAudioFocus() {
        val am = audioManager ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                focusRequest?.let { am.abandonAudioFocusRequest(it) }
                focusRequest = null
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(null)
            }
        }
    }

    private fun computeAmplitude(pcm: ByteArray, offset: Int, length: Int): Float {
        var peak = 0
        var i = offset
        val end = offset + length
        while (i + 1 < end) {
            val lo = pcm[i].toInt() and 0xFF
            val hi = pcm[i + 1].toInt()
            val sample = abs(((hi shl 8) or lo).toShort().toInt())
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
        val langRes = engine.setLanguage(locale)
        if (langRes == TextToSpeech.LANG_MISSING_DATA || langRes == TextToSpeech.LANG_NOT_SUPPORTED) {
            engine.language = Locale.getDefault()
        }
        pickPreferredAndroidVoice(engine, locale, persona.preferFemaleVoice)?.let { voice ->
            runCatching { engine.voice = voice }
        }
        // Keep pitch close to 1.0f so fallback sounds as natural and non-robotic as possible
        engine.setPitch(persona.ttsPitch.coerceIn(0.88f, 1.08f))
        engine.setSpeechRate(persona.ttsRate.coerceIn(0.90f, 1.05f))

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
        abandonAudioFocus()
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

        // Prefer higher-quality network neural Android voices first over robotic local synthesizers
        val ranked = matching.sortedByDescending { it.quality }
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
