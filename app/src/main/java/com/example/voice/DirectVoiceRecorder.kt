package com.example.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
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
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

private const val TAG = "DirectVoiceRecorder"
private const val SAMPLE_RATE = 16000
private const val SILENCE_END_MS = 750L
private const val MAX_UTTERANCE_MS = 20_000L
private const val MIN_SPEECH_MS = 220L
private const val PRE_ROLL_BYTES = SAMPLE_RATE * 2 / 4 // 250ms pre-roll so first syllable isn't clipped

/**
 * Low-latency AudioRecord capture with automatic Voice Activity Detection (VAD).
 * Sends clean 16kHz mono WAV bytes directly to Gemini multimodal audio understanding,
 * supporting fluent Bangla, English, and mixed speech even when Android SpeechRecognizer fails.
 */
class DirectVoiceRecorder {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var captureJob: Job? = null
    private var audioRecord: AudioRecord? = null

    @Volatile
    private var finishRequested = false

    @Volatile
    private var cancelRequested = false

    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val _amplitude = MutableStateFlow(0f)
    val amplitude: StateFlow<Float> = _amplitude.asStateFlow()

    private val _hasDetectedSpeech = MutableStateFlow(false)
    val hasDetectedSpeech: StateFlow<Boolean> = _hasDetectedSpeech.asStateFlow()

    @SuppressLint("MissingPermission")
    fun startListeningForUtterance(
        onUtteranceReady: (ByteArray) -> Unit,
        onError: (String) -> Unit
    ) {
        cancel()
        finishRequested = false
        cancelRequested = false
        _hasDetectedSpeech.value = false

        captureJob = scope.launch {
            val minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuf <= 0) {
                withContext(Dispatchers.Main) {
                    onError("Microphone hardware is not available.")
                }
                return@launch
            }

            val bufferSize = maxOf(minBuf * 2, 6400)
            val record = try {
                AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize
                )
            } catch (e: Exception) {
                Log.e(TAG, "AudioRecord creation failed", e)
                withContext(Dispatchers.Main) {
                    onError("Could not open microphone.")
                }
                return@launch
            }

            if (record.state != AudioRecord.STATE_INITIALIZED) {
                record.release()
                withContext(Dispatchers.Main) {
                    onError("Microphone failed to initialize.")
                }
                return@launch
            }

            audioRecord = record
            val pcmOut = ByteArrayOutputStream()
            val preRoll = ArrayDeque<ByteArray>()
            var preRollBytes = 0
            val chunk = ByteArray(1600) // ~50ms frame

            var speechStarted = false
            var speechStartMs = 0L
            var lastVoiceMs = 0L
            var noiseFloorRms = 220.0
            var calibrationFrames = 0
            val sessionStartMs = System.currentTimeMillis()

            try {
                record.startRecording()
                _isRecording.value = true

                while (isActive && !cancelRequested) {
                    val read = record.read(chunk, 0, chunk.size)
                    if (read <= 0) continue

                    val rms = computeRms(chunk, read)
                    val normAmp = min(1f, (rms / 6500.0).toFloat())
                    _amplitude.value = normAmp

                    val now = System.currentTimeMillis()

                    // Adapt noise floor during first ~250ms before speech starts
                    if (!speechStarted && calibrationFrames < 6) {
                        noiseFloorRms = (noiseFloorRms * calibrationFrames + rms) / (calibrationFrames + 1)
                        calibrationFrames++
                    }

                    val speechThreshold = maxOf(620.0, noiseFloorRms * 2.6)
                    val isVoiceFrame = rms >= speechThreshold

                    if (!speechStarted) {
                        val copy = chunk.copyOf(read)
                        preRoll.addLast(copy)
                        preRollBytes += read
                        while (preRollBytes > PRE_ROLL_BYTES && preRoll.isNotEmpty()) {
                            preRollBytes -= preRoll.removeFirst().size
                        }

                        if (isVoiceFrame) {
                            speechStarted = true
                            speechStartMs = now
                            lastVoiceMs = now
                            _hasDetectedSpeech.value = true
                            while (preRoll.isNotEmpty()) {
                                pcmOut.write(preRoll.removeFirst())
                            }
                            preRollBytes = 0
                        } else if (finishRequested) {
                            break
                        }
                    } else {
                        pcmOut.write(chunk, 0, read)
                        if (isVoiceFrame) {
                            lastVoiceMs = now
                        }
                        val spokeLongEnough = (now - speechStartMs) >= MIN_SPEECH_MS
                        val silentLongEnough = (now - lastVoiceMs) >= SILENCE_END_MS
                        val hitMax = (now - speechStartMs) >= MAX_UTTERANCE_MS

                        if ((spokeLongEnough && silentLongEnough) || hitMax || finishRequested) {
                            break
                        }
                    }

                    // Safety timeout so an open session never leaks indefinitely on total silence
                    if (!speechStarted && (now - sessionStartMs) > 30_000L && finishRequested) {
                        break
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Audio capture error", e)
                if (!cancelRequested) {
                    withContext(Dispatchers.Main) {
                        onError("Microphone capture interrupted.")
                    }
                }
            } finally {
                _isRecording.value = false
                _amplitude.value = 0f
                _hasDetectedSpeech.value = false
                runCatching {
                    record.stop()
                    record.release()
                }
                if (audioRecord === record) audioRecord = null
            }

            if (cancelRequested) return@launch

            val rawPcm = pcmOut.toByteArray()
            if (rawPcm.size >= SAMPLE_RATE / 2) { // at least ~250ms of audio
                val wav = wrapPcmInWav(rawPcm, SAMPLE_RATE)
                withContext(Dispatchers.Main) {
                    onUtteranceReady(wav)
                }
            } else {
                // Restart gently if too short/no speech captured
                withContext(Dispatchers.Main) {
                    onError("")
                }
            }
        }
    }

    fun finishNow() {
        finishRequested = true
    }

    fun cancel() {
        cancelRequested = true
        finishRequested = true
        captureJob?.cancel()
        captureJob = null
        val rec = audioRecord
        audioRecord = null
        if (rec != null) {
            runCatching {
                rec.stop()
                rec.release()
            }
        }
        _isRecording.value = false
        _amplitude.value = 0f
        _hasDetectedSpeech.value = false
    }

    fun shutdown() {
        cancel()
        scope.cancel()
    }

    private fun computeRms(pcm: ByteArray, length: Int): Double {
        var sumSq = 0.0
        var count = 0
        var i = 0
        while (i + 1 < length) {
            val lo = pcm[i].toInt() and 0xFF
            val hi = pcm[i + 1].toInt()
            val sample = ((hi shl 8) or lo).toShort().toDouble()
            sumSq += sample * sample
            count++
            i += 2
        }
        return if (count == 0) 0.0 else sqrt(sumSq / count)
    }

    private fun wrapPcmInWav(pcm: ByteArray, sampleRate: Int): ByteArray {
        val totalDataLen = pcm.size + 36
        val byteRate = sampleRate * 2 // 16-bit mono
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(totalDataLen)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM chunk size
            putShort(1) // PCM format
            putShort(1) // mono
            putInt(sampleRate)
            putInt(byteRate)
            putShort(2) // block align
            putShort(16) // bits per sample
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(pcm.size)
        }.array()

        return ByteArray(44 + pcm.size).also { out ->
            System.arraycopy(header, 0, out, 0, 44)
            System.arraycopy(pcm, 0, out, 44, pcm.size)
        }
    }
}
