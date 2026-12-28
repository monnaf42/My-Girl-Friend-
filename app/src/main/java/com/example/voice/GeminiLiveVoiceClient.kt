package com.example.voice

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.util.Base64
import android.util.Log
import com.example.data.CompanionPersona
import com.example.data.LanguagePreference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.min

private const val TAG = "GeminiLiveVoiceClient"
private const val LIVE_MODEL = "models/gemini-live-1"
private const val INPUT_SAMPLE_RATE = 16000
private const val OUTPUT_SAMPLE_RATE = 24000

/**
 * Full-duplex Gemini Live API WebSocket client (used when user supplies their own Gemini API key).
 * Streams 16kHz PCM microphone audio upward and plays back 24kHz PCM Gemini voice audio in real time.
 */
class GeminiLiveVoiceClient(
    private val onStatusChange: (LiveSessionPhase) -> Unit,
    private val onAmplitudeChange: (Float) -> Unit,
    private val onUserTranscript: (String) -> Unit,
    private val onAssistantTranscript: (String) -> Unit,
    private val onError: (String) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .connectTimeout(12, TimeUnit.SECONDS)
        .build()

    private var webSocket: WebSocket? = null
    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var captureJob: Job? = null

    @Volatile
    private var isMuted = false

    @Volatile
    private var isRunning = false

    private val assistantTextBuffer = StringBuilder()

    fun setMuted(muted: Boolean) {
        isMuted = muted
        if (isRunning) {
            onStatusChange(if (muted) LiveSessionPhase.MUTED else LiveSessionPhase.LISTENING)
        }
    }

    @SuppressLint("MissingPermission")
    fun start(
        apiKey: String,
        persona: CompanionPersona,
        languagePreference: LanguagePreference
    ) {
        stop()
        isRunning = true
        assistantTextBuffer.clear()
        onStatusChange(LiveSessionPhase.CONNECTING)

        val wsUrl = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=$apiKey"
        val request = Request.Builder().url(wsUrl).build()

        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                Log.d(TAG, "Gemini Live WebSocket connected")
                sendSetupMessage(webSocket, persona, languagePreference)
                initAudioTrack()
                startMicCapture(webSocket)
                onStatusChange(if (isMuted) LiveSessionPhase.MUTED else LiveSessionPhase.LISTENING)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleServerMessage(text)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.e(TAG, "Gemini Live WebSocket failure", t)
                if (isRunning) {
                    onError(t.localizedMessage ?: "Live audio connection failed.")
                    stop()
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                Log.d(TAG, "Gemini Live WebSocket closed: $code $reason")
                if (isRunning) {
                    onStatusChange(LiveSessionPhase.IDLE)
                }
                isRunning = false
            }
        })
    }

    private fun sendSetupMessage(
        ws: WebSocket,
        persona: CompanionPersona,
        languagePreference: LanguagePreference
    ) {
        val langHint = when (languagePreference) {
            LanguagePreference.BANGLA -> "Respond naturally in warm, simple Bangla (বাংলা)."
            LanguagePreference.ENGLISH -> "Respond naturally in warm, simple English."
            LanguagePreference.AUTO -> "Mirror the user's language naturally (Bangla or English)."
        }
        val setup = JSONObject().apply {
            put(
                "setup",
                JSONObject().apply {
                    put("model", LIVE_MODEL)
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
                                        JSONObject().put("voiceName", persona.liveVoiceName)
                                    )
                                )
                            )
                        }
                    )
                    put(
                        "systemInstruction",
                        JSONObject().put(
                            "parts",
                            JSONArray().put(
                                JSONObject().put(
                                    "text",
                                    "${persona.systemPrompt}\n- $langHint\n- Keep spoken replies sweet, natural, and concise (1-3 sentences)."
                                )
                            )
                        )
                    )
                }
            )
        }
        ws.send(setup.toString())
    }

    private fun initAudioTrack() {
        val minBuf = AudioTrack.getMinBufferSize(
            OUTPUT_SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        audioTrack = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(OUTPUT_SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(minBuf * 2, 8192))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
            .apply { play() }
    }

    @SuppressLint("MissingPermission")
    private fun startMicCapture(ws: WebSocket) {
        val minBuffer = AudioRecord.getMinBufferSize(
            INPUT_SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val bufferSize = maxOf(minBuffer, 3200)
        val record = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            INPUT_SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufferSize
        )
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            onError("Could not initialize microphone for Live Voice.")
            stop()
            return
        }
        audioRecord = record
        record.startRecording()

        captureJob = scope.launch {
            val pcmBuffer = ByteArray(bufferSize)
            while (isActive && isRunning) {
                val read = record.read(pcmBuffer, 0, pcmBuffer.size)
                if (read > 0 && !isMuted) {
                    val amp = computeNormalizedAmplitude(pcmBuffer, read)
                    onAmplitudeChange(amp)

                    val encoded = Base64.encodeToString(pcmBuffer, 0, read, Base64.NO_WRAP)
                    val chunkJson = JSONObject().put(
                        "realtimeInput",
                        JSONObject().put(
                            "mediaChunks",
                            JSONArray().put(
                                JSONObject()
                                    .put("mimeType", "audio/pcm;rate=16000")
                                    .put("data", encoded)
                            )
                        )
                    )
                    ws.send(chunkJson.toString())
                }
            }
        }
    }

    private fun handleServerMessage(raw: String) {
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return
        val serverContent = json.optJSONObject("serverContent") ?: return

        if (serverContent.optBoolean("interrupted", false)) {
            runCatching {
                audioTrack?.pause()
                audioTrack?.flush()
                audioTrack?.play()
            }
            onStatusChange(if (isMuted) LiveSessionPhase.MUTED else LiveSessionPhase.LISTENING)
        }

        val inputTranscript = serverContent.optJSONObject("inputTranscription")?.optString("text")
        if (!inputTranscript.isNullOrBlank()) {
            onUserTranscript(inputTranscript)
        }

        val outputTranscript = serverContent.optJSONObject("outputTranscription")?.optString("text")
        if (!outputTranscript.isNullOrBlank()) {
            assistantTextBuffer.append(outputTranscript)
            onAssistantTranscript(assistantTextBuffer.toString())
        }

        val modelTurn = serverContent.optJSONObject("modelTurn")
        val parts = modelTurn?.optJSONArray("parts")
        if (parts != null) {
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                val text = part.optString("text")
                if (text.isNotBlank()) {
                    assistantTextBuffer.append(text)
                    onAssistantTranscript(assistantTextBuffer.toString())
                }
                val inlineData = part.optJSONObject("inlineData")
                val mime = inlineData?.optString("mimeType").orEmpty()
                val base64Audio = inlineData?.optString("data").orEmpty()
                if (mime.startsWith("audio/pcm") && base64Audio.isNotEmpty()) {
                    onStatusChange(LiveSessionPhase.SPEAKING)
                    val audioBytes = Base64.decode(base64Audio, Base64.DEFAULT)
                    onAmplitudeChange(computeNormalizedAmplitude(audioBytes, audioBytes.size))
                    audioTrack?.write(audioBytes, 0, audioBytes.size)
                }
            }
        }

        if (serverContent.optBoolean("turnComplete", false)) {
            assistantTextBuffer.clear()
            onStatusChange(if (isMuted) LiveSessionPhase.MUTED else LiveSessionPhase.LISTENING)
        }
    }

    private fun computeNormalizedAmplitude(pcm: ByteArray, length: Int): Float {
        var maxSample = 0
        var i = 0
        while (i + 1 < length) {
            val lo = pcm[i].toInt() and 0xFF
            val hi = pcm[i + 1].toInt()
            val sample = (hi shl 8) or lo
            val absVal = abs(sample)
            if (absVal > maxSample) maxSample = absVal
            i += 2
        }
        return min(1f, maxSample / 12000f)
    }

    fun stop() {
        isRunning = false
        captureJob?.cancel()
        captureJob = null
        runCatching {
            audioRecord?.stop()
            audioRecord?.release()
        }
        audioRecord = null
        runCatching {
            audioTrack?.stop()
            audioTrack?.release()
        }
        audioTrack = null
        runCatching { webSocket?.close(1000, "User ended session") }
        webSocket = null
        onAmplitudeChange(0f)
    }
}

enum class LiveSessionPhase {
    IDLE,
    CONNECTING,
    LISTENING,
    THINKING,
    SPEAKING,
    MUTED
}
