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
import kotlin.math.min
import kotlin.math.sqrt

private const val TAG = "DirectVoiceRecorder"
private const val SAMPLE_RATE = 16000
private const val BYTES_PER_MS = (SAMPLE_RATE * 2) / 1000 // 32 bytes/ms for 16-bit mono
private const val SILENCE_END_MS = 850L
private const val MAX_UTTERANCE_MS = 20_000L
private const val MIN_SPEECH_MS = 200L
private const val PRE_ROLL_BYTES = SAMPLE_RATE * 2 / 3 // ~333ms pre-roll
private const val ROLLING_BUFFER_BYTES = SAMPLE_RATE * 2 * 5 // 5s rolling buffer for manual send
private const val DEAD_MIC_TIMEOUT_MS = 3_200L

/**
 * Low-latency AudioRecord capture with sensitive Voice Activity Detection (VAD)
 * and a rolling fallback buffer so manual "Send Now" works even on soft/low-gain mics.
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

    private val _noMicSignal = MutableStateFlow(false)
    val noMicSignal: StateFlow<Boolean> = _noMicSignal.asStateFlow()

    @SuppressLint("MissingPermission")
    private fun createAudioRecord(bufferSize: Int): AudioRecord? {
        val sources = listOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC
        )
        for (source in sources) {
            val rec = try {
                AudioRecord(
                    source,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize
                )
            } catch (e: Exception) {
                Log.w(TAG, "AudioRecord source=$source creation threw: ${e.localizedMessage}")
                null
            }
            if (rec != null && rec.state == AudioRecord.STATE_INITIALIZED) {
                Log.d(TAG, "AudioRecord initialized with source=$source buffer=$bufferSize")
                return rec
            }
            runCatching { rec?.release() }
        }
        return null
    }

    @SuppressLint("MissingPermission")
    fun startListeningForUtterance(
        onUtteranceReady: (ByteArray) -> Unit,
        onError: (String) -> Unit
    ) {
        cancel()
        finishRequested = false
        cancelRequested = false
        _hasDetectedSpeech.value = false
        _noMicSignal.value = false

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
            val record = createAudioRecord(bufferSize)
            if (record == null) {
                withContext(Dispatchers.Main) {
                    onError("Could not open microphone. Please check permission.")
                }
                return@launch
            }

            audioRecord = record
            val pcmOut = ByteArrayOutputStream()
            val preRoll = ArrayDeque<ByteArray>()
            var preRollBytes = 0
            val rollingBuffer = ArrayDeque<ByteArray>()
            var rollingBytes = 0
            val chunk = ByteArray(1600) // ~50ms frame

            var speechStarted = false
            var speechStartMs = 0L
            var lastVoiceMs = 0L
            var noiseFloorRms = 120.0
            var calibrationFrames = 0
            var maxObservedRms = 0.0
            var deadMicNotified = false
            val sessionStartMs = System.currentTimeMillis()

            try {
                record.startRecording()
                if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    withContext(Dispatchers.Main) {
                        onError("Microphone could not start recording.")
                    }
                    return@launch
                }
                _isRecording.value = true

                while (isActive && !cancelRequested) {
                    val read = record.read(chunk, 0, chunk.size)
                    if (read <= 0) {
                        if (read < 0) {
                            Log.w(TAG, "AudioRecord.read returned error=$read")
                            break
                        }
                        if (finishRequested) break
                        continue
                    }

                    val rms = computeRms(chunk, read)
                    if (rms > maxObservedRms) maxObservedRms = rms
                    // Map softly so quiet mics visibly move the visualizer
                    val normAmp = min(1f, (rms / 2800.0).toFloat())
                    _amplitude.value = normAmp

                    val now = System.currentTimeMillis()

                    // Adapt noise floor gently during first ~250ms, capped so loud noise doesn't deafen VAD
                    if (!speechStarted && calibrationFrames < 5) {
                        noiseFloorRms = ((noiseFloorRms * calibrationFrames + rms) / (calibrationFrames + 1))
                            .coerceAtMost(320.0)
                        calibrationFrames++
                    }

                    // Detect dead/unforwarded mic (strict zeros for > 3.2s, common in muted emulators)
                    if (!deadMicNotified && !speechStarted && (now - sessionStartMs) >= DEAD_MIC_TIMEOUT_MS) {
                        if (maxObservedRms < 4.0) {
                            deadMicNotified = true
                            _noMicSignal.value = true
                            Log.w(TAG, "No microphone signal detected (maxRms=$maxObservedRms)")
                        }
                    } else if (rms >= 15.0 && _noMicSignal.value) {
                        _noMicSignal.value = false
                    }

                    val speechThreshold = maxOf(180.0, noiseFloorRms * 1.9)
                    val isVoiceFrame = rms >= speechThreshold

                    if (!speechStarted) {
                        val copy = chunk.copyOf(read)
                        preRoll.addLast(copy)
                        preRollBytes += read
                        while (preRollBytes > PRE_ROLL_BYTES && preRoll.isNotEmpty()) {
                            preRollBytes -= preRoll.removeFirst().size
                        }

                        // Keep rolling 5s buffer so manual tap-to-send works even for soft speech
                        rollingBuffer.addLast(copy)
                        rollingBytes += read
                        while (rollingBytes > ROLLING_BUFFER_BYTES && rollingBuffer.isNotEmpty()) {
                            rollingBytes -= rollingBuffer.removeFirst().size
                        }

                        if (isVoiceFrame) {
                            speechStarted = true
                            speechStartMs = now
                            lastVoiceMs = now
                            _hasDetectedSpeech.value = true
                            _noMicSignal.value = false
                            while (preRoll.isNotEmpty()) {
                                pcmOut.write(preRoll.removeFirst())
                            }
                            preRollBytes = 0
                        } else if (finishRequested) {
                            // User manually pressed Send/Stop — flush rolling buffer if it has any real audio
                            if (maxObservedRms >= 12.0 && rollingBytes >= BYTES_PER_MS * 350) {
                                while (rollingBuffer.isNotEmpty()) {
                                    pcmOut.write(rollingBuffer.removeFirst())
                                }
                            }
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
                    if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                        record.stop()
                    }
                    record.release()
                }
                if (audioRecord === record) audioRecord = null
            }

            if (cancelRequested) return@launch

            val rawPcm = pcmOut.toByteArray()
            if (rawPcm.size >= BYTES_PER_MS * 280) { // at least ~280ms of audio
                Log.d(TAG, "Utterance captured: ${rawPcm.size} bytes, maxRms=${maxObservedRms.toInt()}")
                val wav = wrapPcmInWav(rawPcm, SAMPLE_RATE)
                withContext(Dispatchers.Main) {
                    onUtteranceReady(wav)
                }
            } else {
                // Nothing loud enough captured — let caller restart gently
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
                if (rec.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    rec.stop()
                }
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
