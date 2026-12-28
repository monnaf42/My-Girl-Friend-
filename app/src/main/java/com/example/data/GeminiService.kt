package com.example.data

import android.util.Base64
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

private const val TAG = "GeminiService"
private const val PRIMARY_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
private const val REST_MODEL = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded"
)

class GeminiService {

    private val okHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    private fun createFirebaseModel(
        modelName: String,
        level: ThinkingLevel,
        systemInstruction: String
    ): GenerativeModel = Firebase.ai.generativeModel(
        modelName = modelName,
        generationConfig = generationConfig {
            thinkingConfig = thinkingConfig {
                thinkingLevel = level
            }
        },
        systemInstruction = content { text(systemInstruction) }
    )

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    suspend fun streamReply(
        persona: CompanionPersona,
        languagePreference: LanguagePreference,
        history: List<ChatMessage>,
        userMessage: String,
        customApiKey: String,
        memories: List<MemoryItem> = emptyList(),
        styleNotes: List<StyleNote> = emptyList(),
        voiceModeHint: Boolean = false,
        onPartialText: (String) -> Unit
    ): Result<String> {
        val systemInstruction = buildSystemInstruction(
            persona = persona,
            languagePreference = languagePreference,
            memories = memories,
            styleNotes = styleNotes,
            voiceModeHint = voiceModeHint
        )

        return if (customApiKey.isNotBlank()) {
            streamViaCustomKey(
                apiKey = customApiKey,
                systemInstruction = systemInstruction,
                history = history,
                userMessage = userMessage,
                onPartialText = onPartialText
            )
        } else {
            streamViaFirebaseAi(
                systemInstruction = systemInstruction,
                history = history,
                userMessage = userMessage,
                preferFastModel = voiceModeHint,
                onPartialText = onPartialText
            )
        }
    }

    /**
     * Streams a reply directly from a raw 16kHz WAV microphone recording using Gemini multimodal audio.
     * Works natively for Bangla, English, and mixed speech even when Android SpeechRecognizer fails.
     */
    suspend fun streamAudioReply(
        persona: CompanionPersona,
        languagePreference: LanguagePreference,
        history: List<ChatMessage>,
        wavBytes: ByteArray,
        customApiKey: String,
        memories: List<MemoryItem> = emptyList(),
        styleNotes: List<StyleNote> = emptyList(),
        onPartialText: (String) -> Unit
    ): Result<String> {
        val systemInstruction = buildSystemInstruction(
            persona = persona,
            languagePreference = languagePreference,
            memories = memories,
            styleNotes = styleNotes,
            voiceModeHint = true
        )
        val audioPrompt = "Listen carefully to the user's spoken audio and reply immediately in the same language (Bangla or English). Respond in 1-2 short, warm, natural spoken sentences."

        return if (customApiKey.isNotBlank()) {
            streamAudioViaCustomKey(
                apiKey = customApiKey,
                systemInstruction = systemInstruction,
                history = history,
                wavBytes = wavBytes,
                prompt = audioPrompt,
                onPartialText = onPartialText
            )
        } else {
            streamAudioViaFirebaseAi(
                systemInstruction = systemInstruction,
                history = history,
                wavBytes = wavBytes,
                prompt = audioPrompt,
                onPartialText = onPartialText
            )
        }
    }

    private fun buildSystemInstruction(
        persona: CompanionPersona,
        languagePreference: LanguagePreference,
        memories: List<MemoryItem>,
        styleNotes: List<StyleNote>,
        voiceModeHint: Boolean
    ): String = buildString {
        append(persona.systemPrompt)
        when (languagePreference) {
            LanguagePreference.BANGLA -> append("\n- Preferred language: Respond primarily in warm, simple Bangla (বাংলা) unless the user clearly writes in English.")
            LanguagePreference.ENGLISH -> append("\n- Preferred language: Respond primarily in simple English unless the user clearly writes in Bangla.")
            LanguagePreference.AUTO -> append("\n- Language mirroring: Always match the language the user just used (Bangla for Bangla, English for English).")
        }
        if (memories.isNotEmpty()) {
            append("\n\nPERSONAL MEMORY (facts the user asked you to remember — use naturally when helpful, never mention a database):")
            memories.take(25).forEach { mem ->
                append("\n- ${mem.content}")
            }
        }
        if (styleNotes.isNotEmpty()) {
            val grouped = styleNotes.groupBy { StyleCategory.fromName(it.category) }
            append("\n\nUSER COMMUNICATION STYLE (mirror this vibe gently like a close friend who knows him well; never force it awkwardly):")
            grouped.forEach { (cat, notes) ->
                val summary = notes.sortedByDescending { it.count }.take(6).joinToString(", ") { it.note }
                if (summary.isNotBlank()) {
                    append("\n- ${cat.label}: $summary")
                }
            }
        }
        if (voiceModeHint) {
            append("\n- Live Voice Style: Reply in natural, spoken sentences (1-3 short sentences max). Avoid heavy Markdown symbols, code blocks, or tables so your voice sounds natural and sweet.")
        }
    }

    private suspend fun streamViaFirebaseAi(
        systemInstruction: String,
        history: List<ChatMessage>,
        userMessage: String,
        preferFastModel: Boolean = false,
        onPartialText: (String) -> Unit
    ): Result<String> {
        val primary = if (preferFastModel) {
            createFirebaseModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL, systemInstruction)
        } else {
            createFirebaseModel(PRIMARY_MODEL, ThinkingLevel.LOW, systemInstruction)
        }
        val fallback = if (preferFastModel) {
            createFirebaseModel(PRIMARY_MODEL, ThinkingLevel.LOW, systemInstruction)
        } else {
            createFirebaseModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL, systemInstruction)
        }
        val firebaseHistory: List<Content> = history.map { msg ->
            content(role = if (msg.isUser) "user" else "model") {
                text(msg.content)
            }
        }

        suspend fun runStream(model: GenerativeModel): String {
            val chat = model.startChat(history = firebaseHistory)
            val buffer = StringBuilder()
            chat.sendMessageStream(userMessage).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    onPartialText(buffer.toString())
                }
            }
            return buffer.toString()
        }

        return try {
            val text = try {
                withTimeout(if (preferFastModel) 15_000L else PRIMARY_TIMEOUT_MS) { runStream(primary) }
            } catch (e: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                Log.w(TAG, "Primary model timed out; falling back", e)
                withTimeout(FALLBACK_TIMEOUT_MS) { runStream(fallback) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!isTransientAiFailure(e)) throw e
                Log.w(TAG, "Primary model transient failure; falling back", e)
                withTimeout(FALLBACK_TIMEOUT_MS) { runStream(fallback) }
            }

            if (text.isNotBlank()) {
                Result.success(text.trim())
            } else {
                Result.failure(IllegalStateException("Gemini returned an empty response. Please try again."))
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Streaming timed out after fallback", e)
            Result.failure(IllegalStateException("Response timed out. Please check your connection and try again."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Firebase AI streaming failed", e)
            Result.failure(IllegalStateException(e.localizedMessage ?: "Could not reach Gemini AI."))
        }
    }

    private suspend fun streamAudioViaFirebaseAi(
        systemInstruction: String,
        history: List<ChatMessage>,
        wavBytes: ByteArray,
        prompt: String,
        onPartialText: (String) -> Unit
    ): Result<String> {
        val fastModel = createFirebaseModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL, systemInstruction)
        val backupModel = createFirebaseModel(PRIMARY_MODEL, ThinkingLevel.LOW, systemInstruction)
        val firebaseHistory: List<Content> = history.map { msg ->
            content(role = if (msg.isUser) "user" else "model") {
                text(msg.content)
            }
        }
        val audioContent = content("user") {
            inlineData(wavBytes, "audio/wav")
            text(prompt)
        }

        suspend fun runAudioStream(model: GenerativeModel): String {
            val chat = model.startChat(history = firebaseHistory)
            val buffer = StringBuilder()
            chat.sendMessageStream(audioContent).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    onPartialText(buffer.toString())
                }
            }
            return buffer.toString()
        }

        return try {
            val text = try {
                withTimeout(15_000L) { runAudioStream(fastModel) }
            } catch (e: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                Log.w(TAG, "Fast audio model timed out; falling back", e)
                withTimeout(25_000L) { runAudioStream(backupModel) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!isTransientAiFailure(e)) throw e
                Log.w(TAG, "Fast audio model transient error; falling back", e)
                withTimeout(25_000L) { runAudioStream(backupModel) }
            }

            if (text.isNotBlank()) {
                Result.success(text.trim())
            } else {
                Result.failure(IllegalStateException("Could not hear anything clear. Please speak again."))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Firebase AI audio streaming failed", e)
            Result.failure(IllegalStateException(e.localizedMessage ?: "Audio reply failed."))
        }
    }

    private suspend fun streamAudioViaCustomKey(
        apiKey: String,
        systemInstruction: String,
        history: List<ChatMessage>,
        wavBytes: ByteArray,
        prompt: String,
        onPartialText: (String) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val contentsArray = JSONArray()
            history.forEach { msg ->
                contentsArray.put(
                    JSONObject().apply {
                        put("role", if (msg.isUser) "user" else "model")
                        put("parts", JSONArray().put(JSONObject().put("text", msg.content)))
                    }
                )
            }
            val b64Audio = Base64.encodeToString(wavBytes, Base64.NO_WRAP)
            contentsArray.put(
                JSONObject().apply {
                    put("role", "user")
                    put(
                        "parts",
                        JSONArray()
                            .put(
                                JSONObject().put(
                                    "inline_data",
                                    JSONObject()
                                        .put("mime_type", "audio/wav")
                                        .put("data", b64Audio)
                                )
                            )
                            .put(JSONObject().put("text", prompt))
                    )
                }
            )
            val payload = JSONObject().apply {
                put(
                    "system_instruction",
                    JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemInstruction)))
                )
                put("contents", contentsArray)
                put("generationConfig", JSONObject().put("temperature", 0.7))
            }
            val url = "https://generativelanguage.googleapis.com/v1beta/models/$REST_MODEL:streamGenerateContent?alt=sse&key=$apiKey"
            val request = Request.Builder()
                .url(url)
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            val buffer = StringBuilder()
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val errBody = response.body?.string().orEmpty()
                    val parsedMsg = runCatching {
                        JSONObject(errBody).getJSONObject("error").getString("message")
                    }.getOrNull()
                    return@withContext Result.failure(
                        IllegalStateException(parsedMsg ?: "Voice request failed (HTTP ${response.code}).")
                    )
                }
                val bodyStream = response.body?.byteStream()
                    ?: return@withContext Result.failure(IllegalStateException("Empty voice response stream."))
                BufferedReader(InputStreamReader(bodyStream, Charsets.UTF_8)).use { reader ->
                    var line: String?
                    while (reader.readLine().also { line = it } != null) {
                        currentCoroutineContext().ensureActive()
                        val trimmed = line.orEmpty().trim()
                        if (!trimmed.startsWith("data:")) continue
                        val jsonPart = trimmed.removePrefix("data:").trim()
                        if (jsonPart.isEmpty() || jsonPart == "[DONE]") continue
                        val chunkJson = runCatching { JSONObject(jsonPart) }.getOrNull() ?: continue
                        val delta = extractTextFromSseChunk(chunkJson)
                        if (delta.isNotEmpty()) {
                            buffer.append(delta)
                            withContext(Dispatchers.Main) { onPartialText(buffer.toString()) }
                        }
                    }
                }
            }
            val finalReply = buffer.toString().trim()
            if (finalReply.isNotBlank()) Result.success(finalReply)
            else Result.failure(IllegalStateException("Could not hear anything clear."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Personal API key audio streaming failed", e)
            Result.failure(IllegalStateException(e.localizedMessage ?: "Audio request failed."))
        }
    }

    private suspend fun streamViaCustomKey(
        apiKey: String,
        systemInstruction: String,
        history: List<ChatMessage>,
        userMessage: String,
        onPartialText: (String) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val contentsArray = JSONArray()
            history.forEach { msg ->
                contentsArray.put(
                    JSONObject().apply {
                        put("role", if (msg.isUser) "user" else "model")
                        put("parts", JSONArray().put(JSONObject().put("text", msg.content)))
                    }
                )
            }
            contentsArray.put(
                JSONObject().apply {
                    put("role", "user")
                    put("parts", JSONArray().put(JSONObject().put("text", userMessage)))
                }
            )

            val payload = JSONObject().apply {
                put(
                    "system_instruction",
                    JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemInstruction)))
                )
                put("contents", contentsArray)
                put(
                    "generationConfig",
                    JSONObject().apply {
                        put("temperature", 0.75)
                    }
                )
            }

            val url = "https://generativelanguage.googleapis.com/v1beta/models/$REST_MODEL:streamGenerateContent?alt=sse&key=$apiKey"
            val request = Request.Builder()
                .url(url)
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            val buffer = StringBuilder()
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val errBody = response.body?.string().orEmpty()
                    val parsedMsg = runCatching {
                        JSONObject(errBody).getJSONObject("error").getString("message")
                    }.getOrNull()
                    return@withContext Result.failure(
                        IllegalStateException(
                            parsedMsg ?: "Personal API key request failed (HTTP ${response.code})."
                        )
                    )
                }

                val bodyStream = response.body?.byteStream()
                    ?: return@withContext Result.failure(IllegalStateException("Empty response stream."))

                BufferedReader(InputStreamReader(bodyStream, Charsets.UTF_8)).use { reader ->
                    var line: String?
                    while (reader.readLine().also { line = it } != null) {
                        currentCoroutineContext().ensureActive()
                        val trimmed = line.orEmpty().trim()
                        if (!trimmed.startsWith("data:")) continue
                        val jsonPart = trimmed.removePrefix("data:").trim()
                        if (jsonPart.isEmpty() || jsonPart == "[DONE]") continue
                        val chunkJson = runCatching { JSONObject(jsonPart) }.getOrNull() ?: continue
                        val delta = extractTextFromSseChunk(chunkJson)
                        if (delta.isNotEmpty()) {
                            buffer.append(delta)
                            withContext(Dispatchers.Main) {
                                onPartialText(buffer.toString())
                            }
                        }
                    }
                }
            }

            val finalReply = buffer.toString().trim()
            if (finalReply.isNotBlank()) {
                Result.success(finalReply)
            } else {
                Result.failure(IllegalStateException("Gemini returned an empty response."))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Personal API key streaming failed", e)
            Result.failure(IllegalStateException(e.localizedMessage ?: "Failed to connect with personal API key."))
        }
    }

    private fun extractTextFromSseChunk(chunkJson: JSONObject): String {
        val candidates = chunkJson.optJSONArray("candidates") ?: return ""
        if (candidates.length() == 0) return ""
        val parts = candidates.optJSONObject(0)
            ?.optJSONObject("content")
            ?.optJSONArray("parts") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until parts.length()) {
            val part = parts.optJSONObject(i) ?: continue
            if (part.optBoolean("thought", false)) continue
            sb.append(part.optString("text", ""))
        }
        return sb.toString()
    }
}
