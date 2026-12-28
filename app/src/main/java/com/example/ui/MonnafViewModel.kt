package com.example.ui

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppDatabase
import com.example.data.AppSettings
import com.example.data.ChatMessage
import com.example.data.ChatRepository
import com.example.data.CompanionPersona
import com.example.data.GeminiService
import com.example.data.LanguagePreference
import com.example.data.MessageSender
import com.example.data.SettingsStore
import com.example.voice.GeminiLiveVoiceClient
import com.example.voice.LiveSessionPhase
import com.example.voice.SpeechToTextManager
import com.example.voice.VoiceBriefingManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val TAG = "MonnafViewModel"

enum class AppDestination {
    CHAT,
    SETTINGS
}

data class LiveVoiceUiState(
    val isOpen: Boolean = false,
    val phase: LiveSessionPhase = LiveSessionPhase.IDLE,
    val isMuted: Boolean = false,
    val usingNativeWebSocket: Boolean = false,
    val userTranscript: String = "",
    val assistantTranscript: String = "",
    val amplitude: Float = 0f,
    val error: String? = null
)

data class MainUiState(
    val destination: AppDestination = AppDestination.CHAT,
    val activePersona: CompanionPersona = CompanionPersona.PREMIKA,
    val inputText: String = "",
    val isGenerating: Boolean = false,
    val streamingText: String = "",
    val errorBanner: String? = null,
    val statusToast: String? = null,
    val liveVoice: LiveVoiceUiState = LiveVoiceUiState()
)

@OptIn(ExperimentalCoroutinesApi::class)
class MonnafViewModel(application: Application) : AndroidViewModel(application) {
    private val settingsStore = SettingsStore(application)
    private val repository = ChatRepository(AppDatabase.getInstance(application).chatDao())
    private val geminiService = GeminiService()
    private val ttsManager = VoiceBriefingManager(application)
    private val sttManager = SpeechToTextManager(application)

    private var generationJob: Job? = null
    private var liveLoopJob: Job? = null
    private var liveVoiceActive = false

    val settings: StateFlow<AppSettings> = settingsStore.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AppSettings()
    )

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private val _personaIdFlow = MutableStateFlow(CompanionPersona.PREMIKA.id)

    val messages: StateFlow<List<ChatMessage>> = _personaIdFlow
        .flatMapLatest { personaId -> repository.observeMessages(personaId) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    val isSpeaking: StateFlow<Boolean> = ttsManager.isSpeaking
    val speakingMessageId: StateFlow<Long?> = ttsManager.speakingMessageId
    val isDictating: StateFlow<Boolean> = sttManager.isListening
    val dictationPartial: StateFlow<String> = sttManager.partialText
    val dictationRms: StateFlow<Float> = sttManager.rmsLevel
    val dictationError: StateFlow<String?> = sttManager.errorMessage

    private val liveWsClient = GeminiLiveVoiceClient(
        onStatusChange = { phase ->
            _uiState.update { state ->
                state.copy(liveVoice = state.liveVoice.copy(phase = phase))
            }
        },
        onAmplitudeChange = { amp ->
            _uiState.update { state ->
                state.copy(liveVoice = state.liveVoice.copy(amplitude = amp))
            }
        },
        onUserTranscript = { text ->
            _uiState.update { state ->
                state.copy(liveVoice = state.liveVoice.copy(userTranscript = text))
            }
        },
        onAssistantTranscript = { text ->
            _uiState.update { state ->
                state.copy(liveVoice = state.liveVoice.copy(assistantTranscript = text))
            }
        },
        onError = { err ->
            _uiState.update { state ->
                state.copy(
                    liveVoice = state.liveVoice.copy(
                        phase = LiveSessionPhase.IDLE,
                        error = err
                    )
                )
            }
        }
    )

    init {
        viewModelScope.launch {
            val loaded = settingsStore.settingsFlow.first()
            val persona = CompanionPersona.fromId(loaded.lastPersonaId)
            _personaIdFlow.value = persona.id
            _uiState.update { it.copy(activePersona = persona) }
        }
    }

    fun selectPersona(persona: CompanionPersona) {
        if (_uiState.value.activePersona == persona && _uiState.value.destination == AppDestination.CHAT) {
            return
        }
        generationJob?.cancel()
        ttsManager.stop()
        sttManager.stopListening()
        _personaIdFlow.value = persona.id
        _uiState.update {
            it.copy(
                destination = AppDestination.CHAT,
                activePersona = persona,
                isGenerating = false,
                streamingText = "",
                errorBanner = null
            )
        }
        viewModelScope.launch {
            settingsStore.setLastPersona(persona.id)
        }
    }

    fun openSettings() {
        _uiState.update { it.copy(destination = AppDestination.SETTINGS, errorBanner = null) }
    }

    fun backToChat() {
        _uiState.update { it.copy(destination = AppDestination.CHAT) }
    }

    fun updateInputText(text: String) {
        _uiState.update { it.copy(inputText = text, errorBanner = null) }
    }

    fun dismissError() {
        _uiState.update { it.copy(errorBanner = null) }
        sttManager.clearError()
    }

    fun consumeToast() {
        _uiState.update { it.copy(statusToast = null) }
    }

    fun sendMessage(overrideText: String? = null) {
        val text = (overrideText ?: _uiState.value.inputText).trim()
        if (text.isEmpty() || _uiState.value.isGenerating) return

        val persona = _uiState.value.activePersona
        val currentSettings = settings.value

        _uiState.update {
            it.copy(
                inputText = if (overrideText == null) "" else it.inputText,
                isGenerating = true,
                streamingText = "",
                errorBanner = null
            )
        }

        generationJob?.cancel()
        generationJob = viewModelScope.launch {
            try {
                val history = repository.getRecentHistory(persona.id, limit = 18)
                repository.addMessage(persona.id, MessageSender.USER, text)

                val result = geminiService.streamReply(
                    persona = persona,
                    languagePreference = currentSettings.languagePreference,
                    history = history,
                    userMessage = text,
                    customApiKey = currentSettings.customApiKey,
                    voiceModeHint = false,
                    onPartialText = { partial ->
                        _uiState.update { it.copy(streamingText = partial) }
                    }
                )

                result.onSuccess { reply ->
                    val msgId = repository.addMessage(persona.id, MessageSender.ASSISTANT, reply)
                    _uiState.update {
                        it.copy(isGenerating = false, streamingText = "")
                    }
                    if (currentSettings.autoTtsEnabled) {
                        ttsManager.speak(reply, persona, messageId = msgId)
                    }
                }.onFailure { err ->
                    val message = err.localizedMessage ?: "Failed to get a response from Gemini."
                    repository.addMessage(persona.id, MessageSender.ASSISTANT, message, isError = true)
                    _uiState.update {
                        it.copy(
                            isGenerating = false,
                            streamingText = "",
                            errorBanner = message
                        )
                    }
                }
            } catch (e: CancellationException) {
                _uiState.update { it.copy(isGenerating = false, streamingText = "") }
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "sendMessage unexpected error", e)
                val message = e.localizedMessage ?: "Unexpected error occurred."
                _uiState.update {
                    it.copy(
                        isGenerating = false,
                        streamingText = "",
                        errorBanner = message
                    )
                }
            }
        }
    }

    fun retryLastPrompt() {
        val lastUser = messages.value.lastOrNull { it.isUser } ?: return
        sendMessage(lastUser.content)
    }

    fun toggleMessageSpeech(message: ChatMessage) {
        if (speakingMessageId.value == message.id && isSpeaking.value) {
            ttsManager.stop()
        } else {
            ttsManager.speak(
                text = message.content,
                persona = _uiState.value.activePersona,
                messageId = message.id
            )
        }
    }

    fun toggleAutoTts() {
        val next = !settings.value.autoTtsEnabled
        if (!next) {
            ttsManager.stop()
        }
        viewModelScope.launch {
            settingsStore.setAutoTts(next)
            _uiState.update {
                it.copy(statusToast = if (next) "Voice briefing enabled" else "Voice briefing muted")
            }
        }
    }

    fun setLanguagePreference(preference: LanguagePreference) {
        viewModelScope.launch {
            settingsStore.setLanguage(preference)
        }
    }

    fun saveApiKey(rawKey: String) {
        viewModelScope.launch {
            settingsStore.saveCustomApiKey(rawKey)
            val toast = if (rawKey.isBlank()) {
                "Personal API key removed — using built-in Gemini AI"
            } else {
                "Personal API key saved securely on this device"
            }
            _uiState.update { it.copy(statusToast = toast) }
        }
    }

    fun testPremikaVoice() {
        val sample = when (settings.value.languagePreference) {
            LanguagePreference.ENGLISH -> "Hey love, I am Premika! Have you eaten today? I am always here for you."
            else -> "হ্যালো জান, আমি তোমার প্রেমিকা! আজ ঠিকমতো খেয়েছো তো? আমি সবসময় তোমার পাশেই আছি।"
        }
        ttsManager.speak(sample, CompanionPersona.PREMIKA)
    }

    fun toggleDictation() {
        if (isDictating.value) {
            sttManager.stopListening()
        } else {
            ttsManager.stop()
            sttManager.startListening(
                languagePreference = settings.value.languagePreference,
                onResult = { transcript ->
                    val current = _uiState.value.inputText.trim()
                    val merged = if (current.isEmpty()) transcript else "$current $transcript"
                    _uiState.update { it.copy(inputText = merged) }
                },
                onError = { msg ->
                    if (!msg.isNullOrBlank()) {
                        _uiState.update { it.copy(errorBanner = msg) }
                    }
                }
            )
        }
    }

    fun clearCurrentPersonaChat() {
        val persona = _uiState.value.activePersona
        generationJob?.cancel()
        ttsManager.stop()
        viewModelScope.launch {
            repository.clearPersona(persona.id)
            _uiState.update {
                it.copy(
                    isGenerating = false,
                    streamingText = "",
                    errorBanner = null,
                    statusToast = "Cleared chat with ${persona.displayName}"
                )
            }
        }
    }

    fun clearAllChats() {
        generationJob?.cancel()
        ttsManager.stop()
        viewModelScope.launch {
            repository.clearAll()
            _uiState.update {
                it.copy(
                    isGenerating = false,
                    streamingText = "",
                    errorBanner = null,
                    statusToast = "All local chat histories cleared"
                )
            }
        }
    }

    // region Live Voice Assistant

    fun openLiveVoice() {
        ttsManager.stop()
        sttManager.stopListening()
        val hasPersonalKey = settings.value.hasCustomApiKey
        _uiState.update {
            it.copy(
                liveVoice = LiveVoiceUiState(
                    isOpen = true,
                    phase = LiveSessionPhase.CONNECTING,
                    isMuted = false,
                    usingNativeWebSocket = hasPersonalKey,
                    userTranscript = "",
                    assistantTranscript = "",
                    amplitude = 0f,
                    error = null
                )
            )
        }
        startLiveVoiceSession()
    }

    fun closeLiveVoice() {
        liveVoiceActive = false
        liveLoopJob?.cancel()
        liveLoopJob = null
        liveWsClient.stop()
        sttManager.stopListening()
        ttsManager.stop()
        _uiState.update {
            it.copy(liveVoice = LiveVoiceUiState(isOpen = false, phase = LiveSessionPhase.IDLE))
        }
    }

    fun switchLivePersona(persona: CompanionPersona) {
        selectPersona(persona)
        if (_uiState.value.liveVoice.isOpen) {
            liveLoopJob?.cancel()
            liveWsClient.stop()
            sttManager.stopListening()
            ttsManager.stop()
            _uiState.update {
                it.copy(
                    liveVoice = it.liveVoice.copy(
                        phase = LiveSessionPhase.CONNECTING,
                        userTranscript = "",
                        assistantTranscript = "",
                        error = null
                    )
                )
            }
            startLiveVoiceSession()
        }
    }

    fun toggleLiveMute() {
        val nextMuted = !_uiState.value.liveVoice.isMuted
        _uiState.update {
            it.copy(
                liveVoice = it.liveVoice.copy(
                    isMuted = nextMuted,
                    phase = if (nextMuted) LiveSessionPhase.MUTED else LiveSessionPhase.LISTENING,
                    amplitude = if (nextMuted) 0f else it.liveVoice.amplitude
                )
            )
        }
        if (_uiState.value.liveVoice.usingNativeWebSocket) {
            liveWsClient.setMuted(nextMuted)
        } else {
            if (nextMuted) {
                sttManager.stopListening()
                ttsManager.stop()
            } else if (liveVoiceActive) {
                beginHandsFreeListenCycle()
            }
        }
    }

    private fun startLiveVoiceSession() {
        val currentSettings = settings.value
        val persona = _uiState.value.activePersona
        liveVoiceActive = true

        if (currentSettings.hasCustomApiKey) {
            // Mode A: Real-time bidirectional PCM audio via Gemini Live API WebSocket
            liveWsClient.start(
                apiKey = currentSettings.customApiKey,
                persona = persona,
                languagePreference = currentSettings.languagePreference
            )
        } else {
            // Mode B: Keyless Firebase AI Logic continuous hands-free voice loop
            liveLoopJob = viewModelScope.launch {
                val greeting = when (currentSettings.languagePreference) {
                    LanguagePreference.ENGLISH -> persona.welcomeEn
                    else -> persona.welcomeBn
                }
                _uiState.update {
                    it.copy(
                        liveVoice = it.liveVoice.copy(
                            phase = LiveSessionPhase.SPEAKING,
                            assistantTranscript = greeting
                        )
                    )
                }
                ttsManager.speak(greeting, persona) {
                    if (liveVoiceActive && !_uiState.value.liveVoice.isMuted) {
                        beginHandsFreeListenCycle()
                    }
                }
            }
        }
    }

    private fun beginHandsFreeListenCycle() {
        if (!liveVoiceActive || _uiState.value.liveVoice.isMuted) return

        _uiState.update {
            it.copy(
                liveVoice = it.liveVoice.copy(
                    phase = LiveSessionPhase.LISTENING,
                    error = null
                )
            )
        }

        sttManager.startListening(
            languagePreference = settings.value.languagePreference,
            onResult = { spokenText ->
                if (!liveVoiceActive) return@startListening
                _uiState.update {
                    it.copy(
                        liveVoice = it.liveVoice.copy(
                            phase = LiveSessionPhase.THINKING,
                            userTranscript = spokenText,
                            assistantTranscript = ""
                        )
                    )
                }
                respondInLiveVoiceLoop(spokenText)
            },
            onError = { err ->
                if (!liveVoiceActive || _uiState.value.liveVoice.isMuted) return@startListening
                if (err != null && err.contains("permission", ignoreCase = true)) {
                    _uiState.update {
                        it.copy(
                            liveVoice = it.liveVoice.copy(
                                phase = LiveSessionPhase.IDLE,
                                error = err
                            )
                        )
                    }
                } else {
                    // Gently resume listening on silence or transient hiccup
                    viewModelScope.launch {
                        delay(500)
                        if (liveVoiceActive && !_uiState.value.liveVoice.isMuted) {
                            beginHandsFreeListenCycle()
                        }
                    }
                }
            }
        )
    }

    private fun respondInLiveVoiceLoop(spokenText: String) {
        val persona = _uiState.value.activePersona
        val currentSettings = settings.value

        liveLoopJob?.cancel()
        liveLoopJob = viewModelScope.launch {
            val history = repository.getRecentHistory(persona.id, limit = 12)
            repository.addMessage(persona.id, MessageSender.USER, spokenText)

            val result = geminiService.streamReply(
                persona = persona,
                languagePreference = currentSettings.languagePreference,
                history = history,
                userMessage = spokenText,
                customApiKey = "",
                voiceModeHint = true,
                onPartialText = { partial ->
                    _uiState.update {
                        it.copy(
                            liveVoice = it.liveVoice.copy(assistantTranscript = partial)
                        )
                    }
                }
            )

            result.onSuccess { reply ->
                if (!liveVoiceActive) return@onSuccess
                val msgId = repository.addMessage(persona.id, MessageSender.ASSISTANT, reply)
                _uiState.update {
                    it.copy(
                        liveVoice = it.liveVoice.copy(
                            phase = LiveSessionPhase.SPEAKING,
                            assistantTranscript = reply
                        )
                    )
                }
                ttsManager.speak(reply, persona, messageId = msgId) {
                    if (liveVoiceActive && !_uiState.value.liveVoice.isMuted) {
                        beginHandsFreeListenCycle()
                    }
                }
            }.onFailure { err ->
                if (!liveVoiceActive) return@onFailure
                _uiState.update {
                    it.copy(
                        liveVoice = it.liveVoice.copy(
                            phase = LiveSessionPhase.IDLE,
                            error = err.localizedMessage ?: "Live reply failed."
                        )
                    )
                }
            }
        }
    }

    // endregion

    override fun onCleared() {
        liveVoiceActive = false
        liveWsClient.stop()
        ttsManager.shutdown()
        sttManager.shutdown()
        super.onCleared()
    }
}
