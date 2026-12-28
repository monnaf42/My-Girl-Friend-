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
import com.example.data.MemoryCategory
import com.example.data.MemoryItem
import com.example.data.MemoryRepository
import com.example.data.MessageSender
import com.example.data.SensitiveInfoGuard
import com.example.data.SettingsStore
import com.example.data.StyleCategory
import com.example.data.StyleLearner
import com.example.data.StyleNote
import com.example.data.StyleRepository
import com.example.voice.DirectVoiceRecorder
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
    MEMORY,
    STYLE,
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
    private val database = AppDatabase.getInstance(application)
    private val settingsStore = SettingsStore(application)
    private val repository = ChatRepository(database.chatDao())
    private val memoryRepository = MemoryRepository(database.memoryDao())
    private val styleRepository = StyleRepository(database.styleDao())
    private val styleLearner = StyleLearner(styleRepository)
    private val geminiService = GeminiService()
    private val ttsManager = VoiceBriefingManager(application)
    private val sttManager = SpeechToTextManager(application)
    private val directRecorder = DirectVoiceRecorder()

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

    val memories: StateFlow<List<MemoryItem>> = memoryRepository.allMemories
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    val styleNotes: StateFlow<List<StyleNote>> = styleRepository.allStyleNotes
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    val isSpeaking: StateFlow<Boolean> = ttsManager.isSpeaking
    val isSynthesizingSpeech: StateFlow<Boolean> = ttsManager.isSynthesizing
    val speakingMessageId: StateFlow<Long?> = ttsManager.speakingMessageId
    val speakingAmplitude: StateFlow<Float> = ttsManager.audioAmplitude
    val isDictating: StateFlow<Boolean> = directRecorder.isRecording
    val dictationPartial: StateFlow<String> = sttManager.partialText
    val dictationRms: StateFlow<Float> = directRecorder.amplitude
    val isSpeechDetected: StateFlow<Boolean> = directRecorder.hasDetectedSpeech
    val noMicSignal: StateFlow<Boolean> = directRecorder.noMicSignal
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
        viewModelScope.launch {
            ttsManager.voiceNotice.collect { notice ->
                if (!notice.isNullOrBlank()) {
                    _uiState.update { state ->
                        state.copy(
                            statusToast = notice,
                            liveVoice = if (state.liveVoice.isOpen) {
                                state.liveVoice.copy(error = notice)
                            } else {
                                state.liveVoice
                            }
                        )
                    }
                    ttsManager.clearVoiceNotice()
                }
            }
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

    fun openMemory() {
        _uiState.update { it.copy(destination = AppDestination.MEMORY, errorBanner = null) }
    }

    fun openStyle() {
        _uiState.update { it.copy(destination = AppDestination.STYLE, errorBanner = null) }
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

                // Intercept explicit "মনে রাখো ..." / "remember ..." requests locally
                when (val extracted = SensitiveInfoGuard.extractRememberFact(text)) {
                    is SensitiveInfoGuard.RememberExtraction.Fact -> {
                        val saved = memoryRepository.saveSafeMemory(
                            rawContent = extracted.content,
                            category = extracted.suggestedCategory
                        )
                        if (saved != null) {
                            _uiState.update {
                                it.copy(statusToast = "মনে রাখলাম: ${saved.content}")
                            }
                        } else {
                            _uiState.update {
                                it.copy(statusToast = "পাসওয়ার্ড, OTP বা গোপন কোড সেভ করা হয়নি।")
                            }
                        }
                    }

                    SensitiveInfoGuard.RememberExtraction.BlockedSensitive -> {
                        _uiState.update {
                            it.copy(statusToast = "পাসওয়ার্ড, OTP বা গোপন কোড সেভ করা হয়নি।")
                        }
                    }

                    SensitiveInfoGuard.RememberExtraction.None -> Unit
                }

                // Learn the user's speaking style strictly on-device when enabled
                if (currentSettings.learnStyleEnabled) {
                    styleLearner.learnFromMessage(text)
                }

                val savedMemories = memoryRepository.getRecentMemories(limit = 25)
                val savedStyle = if (currentSettings.learnStyleEnabled) {
                    styleRepository.getTopStyleNotes(limit = 35)
                } else {
                    emptyList()
                }

                val result = geminiService.streamReply(
                    persona = persona,
                    languagePreference = currentSettings.languagePreference,
                    history = history,
                    userMessage = text,
                    customApiKey = currentSettings.customApiKey,
                    memories = savedMemories,
                    styleNotes = savedStyle,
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
                        ttsManager.speak(
                            text = reply,
                            persona = persona,
                            messageId = msgId,
                            customApiKey = currentSettings.customApiKey
                        )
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
        val active = speakingMessageId.value == message.id &&
            (isSpeaking.value || isSynthesizingSpeech.value)
        if (active) {
            ttsManager.stop()
        } else {
            ttsManager.speak(
                text = message.content,
                persona = _uiState.value.activePersona,
                messageId = message.id,
                customApiKey = settings.value.customApiKey
            )
        }
    }

    fun speakWelcomeGreeting() {
        val persona = _uiState.value.activePersona
        val intro = if (settings.value.languagePreference == LanguagePreference.ENGLISH) {
            persona.liveIntroEn
        } else {
            persona.liveIntroBn
        }
        ttsManager.speak(
            text = intro,
            persona = persona,
            customApiKey = settings.value.customApiKey
        )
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

    fun testPersonaVoice(persona: CompanionPersona) {
        val sample = when (settings.value.languagePreference) {
            LanguagePreference.ENGLISH -> persona.sampleVoiceEn
            else -> persona.sampleVoiceBn
        }
        ttsManager.speak(
            text = sample,
            persona = persona,
            customApiKey = settings.value.customApiKey
        )
    }

    fun testPremikaVoice() = testPersonaVoice(CompanionPersona.PREMIKA)

    fun toggleDictation() {
        if (directRecorder.isRecording.value) {
            directRecorder.finishNow()
            return
        }
        ttsManager.stop()
        sttManager.stopListening()
        _uiState.update { it.copy(errorBanner = null) }

        directRecorder.startListeningForUtterance(
            onUtteranceReady = { wavBytes ->
                sendVoiceMessageInChat(wavBytes)
            },
            onError = { msg ->
                if (msg.isNotBlank()) {
                    _uiState.update { it.copy(errorBanner = msg) }
                }
            }
        )
    }

    private fun sendVoiceMessageInChat(wavBytes: ByteArray) {
        if (_uiState.value.isGenerating) return
        val persona = _uiState.value.activePersona
        val currentSettings = settings.value

        _uiState.update {
            it.copy(
                isGenerating = true,
                streamingText = "",
                errorBanner = null
            )
        }

        generationJob?.cancel()
        generationJob = viewModelScope.launch {
            try {
                val history = repository.getRecentHistory(persona.id, limit = 16)
                repository.addMessage(persona.id, MessageSender.USER, "🎤 Voice message")

                val savedMemories = memoryRepository.getRecentMemories(limit = 25)
                val savedStyle = if (currentSettings.learnStyleEnabled) {
                    styleRepository.getTopStyleNotes(limit = 35)
                } else {
                    emptyList()
                }

                val result = geminiService.streamAudioReply(
                    persona = persona,
                    languagePreference = currentSettings.languagePreference,
                    history = history,
                    wavBytes = wavBytes,
                    customApiKey = currentSettings.customApiKey,
                    memories = savedMemories,
                    styleNotes = savedStyle,
                    onPartialText = { partial ->
                        _uiState.update { it.copy(streamingText = partial) }
                    }
                )

                result.onSuccess { reply ->
                    val msgId = repository.addMessage(persona.id, MessageSender.ASSISTANT, reply)
                    _uiState.update { it.copy(isGenerating = false, streamingText = "") }
                    // Always speak back immediately when the user sent a voice message
                    ttsManager.speak(
                        text = reply,
                        persona = persona,
                        messageId = msgId,
                        customApiKey = currentSettings.customApiKey
                    )
                }.onFailure { err ->
                    val message = err.localizedMessage ?: "Voice reply failed. Please try again."
                    repository.addMessage(persona.id, MessageSender.ASSISTANT, message, isError = true)
                    _uiState.update {
                        it.copy(isGenerating = false, streamingText = "", errorBanner = message)
                    }
                }
            } catch (e: CancellationException) {
                _uiState.update { it.copy(isGenerating = false, streamingText = "") }
                throw e
            }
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

    // region Memory & Learn My Style

    fun toggleLearnStyle() {
        val next = !settings.value.learnStyleEnabled
        viewModelScope.launch {
            settingsStore.setLearnStyle(next)
            _uiState.update {
                it.copy(
                    statusToast = if (next) {
                        "Learn My Style enabled"
                    } else {
                        "Learn My Style paused"
                    }
                )
            }
        }
    }

    fun addMemory(content: String, category: MemoryCategory) {
        viewModelScope.launch {
            val saved = memoryRepository.saveSafeMemory(content, category)
            _uiState.update {
                it.copy(
                    statusToast = if (saved != null) {
                        "Memory saved on device"
                    } else {
                        "পাসওয়ার্ড, OTP বা গোপন কোড সেভ করা হয়নি।"
                    }
                )
            }
        }
    }

    fun updateMemory(item: MemoryItem, content: String, category: MemoryCategory) {
        viewModelScope.launch {
            val ok = memoryRepository.updateSafeMemory(item, content, category)
            _uiState.update {
                it.copy(
                    statusToast = if (ok) {
                        "Memory updated"
                    } else {
                        "পাসওয়ার্ড, OTP বা গোপন কোড সেভ করা হয়নি।"
                    }
                )
            }
        }
    }

    fun deleteMemory(item: MemoryItem) {
        viewModelScope.launch {
            memoryRepository.delete(item)
            _uiState.update { it.copy(statusToast = "Memory deleted") }
        }
    }

    fun clearAllMemories() {
        viewModelScope.launch {
            memoryRepository.clearAll()
            _uiState.update { it.copy(statusToast = "All saved memories cleared") }
        }
    }

    fun addStyleNote(category: StyleCategory, note: String) {
        viewModelScope.launch {
            val ok = styleRepository.upsertSafeObservation(category, note)
            _uiState.update {
                it.copy(
                    statusToast = if (ok) {
                        "Style note saved"
                    } else {
                        "পাসওয়ার্ড, OTP বা গোপন কোড সেভ করা হয়নি।"
                    }
                )
            }
        }
    }

    fun updateStyleNote(item: StyleNote, category: StyleCategory, note: String) {
        viewModelScope.launch {
            val ok = styleRepository.updateSafeNote(item, note, category)
            _uiState.update {
                it.copy(
                    statusToast = if (ok) {
                        "Style note updated"
                    } else {
                        "পাসওয়ার্ড, OTP বা গোপন কোড সেভ করা হয়নি।"
                    }
                )
            }
        }
    }

    fun deleteStyleNote(note: StyleNote) {
        viewModelScope.launch {
            styleRepository.delete(note)
            _uiState.update { it.copy(statusToast = "Style note removed") }
        }
    }

    fun clearAllStyleNotes() {
        viewModelScope.launch {
            styleRepository.clearAll()
            _uiState.update { it.copy(statusToast = "Learned style reset") }
        }
    }

    // endregion

    // region Live Voice Assistant

    fun openLiveVoice() {
        ttsManager.stop()
        sttManager.stopListening()
        directRecorder.cancel()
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
        directRecorder.cancel()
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
            directRecorder.cancel()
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

    fun interruptAndListenNow() {
        if (!liveVoiceActive || _uiState.value.liveVoice.usingNativeWebSocket) return
        if (directRecorder.isRecording.value) {
            // Finish current utterance early so Gemini replies right now!
            directRecorder.finishNow()
        } else {
            liveLoopJob?.cancel()
            ttsManager.stop()
            _uiState.update {
                it.copy(liveVoice = it.liveVoice.copy(isMuted = false, error = null))
            }
            beginHandsFreeListenCycle()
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
                directRecorder.cancel()
                sttManager.stopListening()
                ttsManager.stop()
            } else if (liveVoiceActive) {
                beginHandsFreeListenCycle()
            }
        }
    }

    fun replayLiveIntro() {
        if (!liveVoiceActive || _uiState.value.liveVoice.usingNativeWebSocket) return
        liveLoopJob?.cancel()
        directRecorder.cancel()
        ttsManager.stop()
        speakLiveIntroductionAndThenListen()
    }

    fun sendTextInLiveVoice(rawText: String) {
        val text = rawText.trim()
        if (text.isEmpty() || !liveVoiceActive) return
        val persona = _uiState.value.activePersona
        val currentSettings = settings.value

        liveLoopJob?.cancel()
        directRecorder.cancel()
        ttsManager.stop()

        _uiState.update {
            it.copy(
                liveVoice = it.liveVoice.copy(
                    phase = LiveSessionPhase.THINKING,
                    isMuted = false,
                    userTranscript = text,
                    assistantTranscript = "",
                    error = null
                )
            )
        }

        liveLoopJob = viewModelScope.launch {
            val history = repository.getRecentHistory(persona.id, limit = 10)
            repository.addMessage(persona.id, MessageSender.USER, text)

            if (currentSettings.learnStyleEnabled) {
                styleLearner.learnFromMessage(text)
            }
            val savedMemories = memoryRepository.getRecentMemories(limit = 25)
            val savedStyle = if (currentSettings.learnStyleEnabled) {
                styleRepository.getTopStyleNotes(limit = 35)
            } else {
                emptyList()
            }

            val result = geminiService.streamReply(
                persona = persona,
                languagePreference = currentSettings.languagePreference,
                history = history,
                userMessage = text,
                customApiKey = currentSettings.customApiKey,
                memories = savedMemories,
                styleNotes = savedStyle,
                voiceModeHint = true,
                onPartialText = { partial ->
                    _uiState.update {
                        it.copy(liveVoice = it.liveVoice.copy(assistantTranscript = partial))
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
                ttsManager.speak(
                    text = reply,
                    persona = persona,
                    messageId = msgId,
                    customApiKey = currentSettings.customApiKey
                ) {
                    if (liveVoiceActive && !_uiState.value.liveVoice.isMuted) {
                        beginHandsFreeListenCycle()
                    }
                }
            }.onFailure { err ->
                if (!liveVoiceActive) return@onFailure
                _uiState.update {
                    it.copy(
                        liveVoice = it.liveVoice.copy(
                            phase = LiveSessionPhase.LISTENING,
                            error = err.localizedMessage ?: "উত্তর আনা যায়নি। আবার চেষ্টা করুন।"
                        )
                    )
                }
                beginHandsFreeListenCycle()
            }
        }
    }

    private fun startLiveVoiceSession() {
        val currentSettings = settings.value
        val persona = _uiState.value.activePersona
        liveVoiceActive = true

        if (currentSettings.hasCustomApiKey) {
            liveWsClient.start(
                apiKey = currentSettings.customApiKey,
                persona = persona,
                languagePreference = currentSettings.languagePreference
            )
        } else {
            // Always greet and introduce the character aloud first, then listen automatically!
            speakLiveIntroductionAndThenListen()
        }
    }

    private fun speakLiveIntroductionAndThenListen() {
        if (!liveVoiceActive) return
        val persona = _uiState.value.activePersona
        val currentSettings = settings.value
        val intro = if (currentSettings.languagePreference == LanguagePreference.ENGLISH) {
            persona.liveIntroEn
        } else {
            persona.liveIntroBn
        }

        _uiState.update {
            it.copy(
                liveVoice = it.liveVoice.copy(
                    phase = LiveSessionPhase.SPEAKING,
                    userTranscript = "",
                    assistantTranscript = intro,
                    error = null
                )
            )
        }

        ttsManager.speak(
            text = intro,
            persona = persona,
            customApiKey = currentSettings.customApiKey
        ) {
            if (liveVoiceActive && !_uiState.value.liveVoice.isMuted) {
                beginHandsFreeListenCycle()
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

        directRecorder.startListeningForUtterance(
            onUtteranceReady = { wavBytes ->
                if (!liveVoiceActive || _uiState.value.liveVoice.isMuted) return@startListeningForUtterance
                _uiState.update {
                    it.copy(
                        liveVoice = it.liveVoice.copy(
                            phase = LiveSessionPhase.THINKING,
                            userTranscript = "আপনার কথা শুনলাম…",
                            assistantTranscript = ""
                        )
                    )
                }
                respondInLiveVoiceAudio(wavBytes)
            },
            onError = { err ->
                if (!liveVoiceActive || _uiState.value.liveVoice.isMuted) return@startListeningForUtterance
                if (err.isNotBlank()) {
                    _uiState.update {
                        it.copy(
                            liveVoice = it.liveVoice.copy(
                                phase = LiveSessionPhase.IDLE,
                                error = err
                            )
                        )
                    }
                } else {
                    viewModelScope.launch {
                        delay(180)
                        if (liveVoiceActive && !_uiState.value.liveVoice.isMuted) {
                            beginHandsFreeListenCycle()
                        }
                    }
                }
            }
        )
    }

    private fun respondInLiveVoiceAudio(wavBytes: ByteArray) {
        val persona = _uiState.value.activePersona
        val currentSettings = settings.value

        liveLoopJob?.cancel()
        liveLoopJob = viewModelScope.launch {
            val history = repository.getRecentHistory(persona.id, limit = 10)
            repository.addMessage(persona.id, MessageSender.USER, "🎤 Live voice")

            val savedMemories = memoryRepository.getRecentMemories(limit = 25)
            val savedStyle = if (currentSettings.learnStyleEnabled) {
                styleRepository.getTopStyleNotes(limit = 35)
            } else {
                emptyList()
            }

            val result = geminiService.streamAudioReply(
                persona = persona,
                languagePreference = currentSettings.languagePreference,
                history = history,
                wavBytes = wavBytes,
                customApiKey = currentSettings.customApiKey,
                memories = savedMemories,
                styleNotes = savedStyle,
                onPartialText = { partial ->
                    _uiState.update {
                        it.copy(liveVoice = it.liveVoice.copy(assistantTranscript = partial))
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
                ttsManager.speak(
                    text = reply,
                    persona = persona,
                    messageId = msgId,
                    customApiKey = currentSettings.customApiKey
                ) {
                    if (liveVoiceActive && !_uiState.value.liveVoice.isMuted) {
                        beginHandsFreeListenCycle()
                    }
                }
            }.onFailure { err ->
                if (!liveVoiceActive) return@onFailure
                _uiState.update {
                    it.copy(
                        liveVoice = it.liveVoice.copy(
                            phase = LiveSessionPhase.LISTENING,
                            error = err.localizedMessage ?: "আবার বলুন, শুনতে পাইনি।"
                        )
                    )
                }
                delay(700)
                if (liveVoiceActive && !_uiState.value.liveVoice.isMuted) {
                    beginHandsFreeListenCycle()
                }
            }
        }
    }

    // endregion

    override fun onCleared() {
        liveVoiceActive = false
        liveWsClient.stop()
        directRecorder.shutdown()
        ttsManager.shutdown()
        sttManager.shutdown()
        super.onCleared()
    }
}
