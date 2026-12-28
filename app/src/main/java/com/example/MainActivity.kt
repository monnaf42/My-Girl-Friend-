package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.configureAppCheck
import com.example.ui.AppDestination
import com.example.ui.MonnafViewModel
import com.example.ui.components.SidebarContent
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.LiveVoiceOverlay
import com.example.ui.screens.MemoryScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.StyleScreen
import com.example.ui.theme.MonnafTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent before any UI or ViewModels.
        configureAppCheck(this, intent)

        // STEP 2: Full-bleed edge-to-edge UI
        enableEdgeToEdge()

        setContent {
            MonnafTheme {
                MonnafApp()
            }
        }
    }
}

@Composable
private fun MonnafApp(viewModel: MonnafViewModel = viewModel()) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val memories by viewModel.memories.collectAsStateWithLifecycle()
    val styleNotes by viewModel.styleNotes.collectAsStateWithLifecycle()
    val isSpeaking by viewModel.isSpeaking.collectAsStateWithLifecycle()
    val isSynthesizingSpeech by viewModel.isSynthesizingSpeech.collectAsStateWithLifecycle()
    val speakingMessageId by viewModel.speakingMessageId.collectAsStateWithLifecycle()
    val speakingAmplitude by viewModel.speakingAmplitude.collectAsStateWithLifecycle()
    val isDictating by viewModel.isDictating.collectAsStateWithLifecycle()
    val dictationPartial by viewModel.dictationPartial.collectAsStateWithLifecycle()
    val dictationRms by viewModel.dictationRms.collectAsStateWithLifecycle()
    val isSpeechDetected by viewModel.isSpeechDetected.collectAsStateWithLifecycle()
    val noMicSignal by viewModel.noMicSignal.collectAsStateWithLifecycle()

    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
        )
    }
    var pendingMicAction by remember { mutableStateOf<String?>(null) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMicPermission = granted
        val action = pendingMicAction
        pendingMicAction = null
        if (granted) {
            when (action) {
                "dictate" -> viewModel.toggleDictation()
                "live" -> viewModel.openLiveVoice()
            }
        } else {
            Toast.makeText(
                context,
                "Microphone permission is required for voice features.",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    LaunchedEffect(uiState.statusToast) {
        val toastMsg = uiState.statusToast
        if (!toastMsg.isNullOrBlank()) {
            Toast.makeText(context, toastMsg, Toast.LENGTH_SHORT).show()
            viewModel.consumeToast()
        }
    }

    val requestDictation = {
        if (hasMicPermission) {
            viewModel.toggleDictation()
        } else {
            pendingMicAction = "dictate"
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val requestLiveVoice = {
        if (hasMicPermission) {
            viewModel.openLiveVoice()
        } else {
            pendingMicAction = "live"
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isExpanded = maxWidth >= 840.dp

        val mainContent: @Composable () -> Unit = {
            when (uiState.destination) {
                AppDestination.CHAT -> ChatScreen(
                    persona = uiState.activePersona,
                    messages = messages,
                    inputText = uiState.inputText,
                    isGenerating = uiState.isGenerating,
                    streamingText = uiState.streamingText,
                    autoTtsEnabled = settings.autoTtsEnabled,
                    languagePreference = settings.languagePreference,
                    isSpeaking = isSpeaking,
                    isSynthesizingSpeech = isSynthesizingSpeech,
                    speakingMessageId = speakingMessageId,
                    isDictating = isDictating,
                    dictationPartial = dictationPartial,
                    errorBanner = uiState.errorBanner,
                    showMenuButton = !isExpanded,
                    onOpenMenu = { scope.launch { drawerState.open() } },
                    onSelectPersona = { viewModel.selectPersona(it) },
                    onInputChange = { viewModel.updateInputText(it) },
                    onSend = { viewModel.sendMessage(it) },
                    onToggleDictation = requestDictation,
                    onToggleAutoTts = { viewModel.toggleAutoTts() },
                    onToggleMessageSpeak = { viewModel.toggleMessageSpeech(it) },
                    onOpenLiveVoice = requestLiveVoice,
                    onClearChat = { viewModel.clearCurrentPersonaChat() },
                    onRetry = { viewModel.retryLastPrompt() },
                    onDismissError = { viewModel.dismissError() },
                    onCopied = {
                        Toast.makeText(
                            context,
                            context.getString(R.string.chat_copied_toast),
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    onSpeakWelcome = { viewModel.speakWelcomeGreeting() }
                )

                AppDestination.MEMORY -> MemoryScreen(
                    memories = memories,
                    onBack = { viewModel.backToChat() },
                    onAddMemory = { content, category -> viewModel.addMemory(content, category) },
                    onUpdateMemory = { item, content, category -> viewModel.updateMemory(item, content, category) },
                    onDeleteMemory = { viewModel.deleteMemory(it) },
                    onClearAll = { viewModel.clearAllMemories() }
                )

                AppDestination.STYLE -> StyleScreen(
                    styleNotes = styleNotes,
                    learnStyleEnabled = settings.learnStyleEnabled,
                    onBack = { viewModel.backToChat() },
                    onToggleLearnStyle = { viewModel.toggleLearnStyle() },
                    onAddStyleNote = { category, note -> viewModel.addStyleNote(category, note) },
                    onUpdateStyleNote = { item, category, note -> viewModel.updateStyleNote(item, category, note) },
                    onDeleteStyleNote = { viewModel.deleteStyleNote(it) },
                    onClearAll = { viewModel.clearAllStyleNotes() }
                )

                AppDestination.SETTINGS -> SettingsScreen(
                    settings = settings,
                    onBack = { viewModel.backToChat() },
                    onSaveApiKey = { viewModel.saveApiKey(it) },
                    onToggleAutoTts = { viewModel.toggleAutoTts() },
                    onSelectLanguage = { viewModel.setLanguagePreference(it) },
                    onTestPersonaVoice = { viewModel.testPersonaVoice(it) },
                    onClearAllChats = { viewModel.clearAllChats() }
                )
            }
        }

        if (isExpanded) {
            Row(modifier = Modifier.fillMaxSize()) {
                SidebarContent(
                    activePersona = uiState.activePersona,
                    destination = uiState.destination,
                    hasCustomApiKey = settings.hasCustomApiKey,
                    memoryCount = memories.size,
                    styleCount = styleNotes.size,
                    onSelectPersona = { viewModel.selectPersona(it) },
                    onOpenLiveVoice = requestLiveVoice,
                    onOpenMemory = { viewModel.openMemory() },
                    onOpenStyle = { viewModel.openStyle() },
                    onOpenSettings = { viewModel.openSettings() }
                )
                Box(modifier = Modifier.weight(1f)) {
                    mainContent()
                }
            }
        } else {
            ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = {
                    SidebarContent(
                        activePersona = uiState.activePersona,
                        destination = uiState.destination,
                        hasCustomApiKey = settings.hasCustomApiKey,
                        memoryCount = memories.size,
                        styleCount = styleNotes.size,
                        onSelectPersona = { persona ->
                            scope.launch { drawerState.close() }
                            viewModel.selectPersona(persona)
                        },
                        onOpenLiveVoice = {
                            scope.launch { drawerState.close() }
                            requestLiveVoice()
                        },
                        onOpenMemory = {
                            scope.launch { drawerState.close() }
                            viewModel.openMemory()
                        },
                        onOpenStyle = {
                            scope.launch { drawerState.close() }
                            viewModel.openStyle()
                        },
                        onOpenSettings = {
                            scope.launch { drawerState.close() }
                            viewModel.openSettings()
                        }
                    )
                }
            ) {
                mainContent()
            }
        }

        // Full-Screen Immersive Live Voice Overlay
        AnimatedVisibility(
            visible = uiState.liveVoice.isOpen,
            enter = fadeIn() + slideInVertically(initialOffsetY = { it / 6 }),
            exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 6 })
        ) {
            val activeAmplitude = if (uiState.liveVoice.usingNativeWebSocket) {
                uiState.liveVoice.amplitude
            } else {
                if (isSpeaking) speakingAmplitude else dictationRms
            }

            LiveVoiceOverlay(
                persona = uiState.activePersona,
                state = uiState.liveVoice,
                liveAmplitude = activeAmplitude,
                hasMicPermission = hasMicPermission,
                isSpeechDetected = isSpeechDetected,
                noMicSignal = noMicSignal,
                isSynthesizingSpeech = isSynthesizingSpeech,
                onRequestMicPermission = {
                    pendingMicAction = "live"
                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                },
                onSwitchPersona = { viewModel.switchLivePersona(it) },
                onToggleMute = { viewModel.toggleLiveMute() },
                onInterruptOrSendNow = { viewModel.interruptAndListenNow() },
                onReplayIntro = { viewModel.replayLiveIntro() },
                onSendTextPrompt = { viewModel.sendTextInLiveVoice(it) },
                onEndSession = { viewModel.closeLiveVoice() }
            )
        }
    }
}
