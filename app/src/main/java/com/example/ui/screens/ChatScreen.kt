package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.ChatMessage
import com.example.data.CompanionPersona
import com.example.data.LanguagePreference
import com.example.ui.components.AmbientSparkleBackdrop
import com.example.ui.components.MessageBubble
import com.example.ui.components.PersonaAvatar
import com.example.ui.components.StreamingBubble
import com.example.ui.theme.AccentPink
import com.example.ui.theme.BorderBright
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.ErrorContainerDark
import com.example.ui.theme.ErrorSoft
import com.example.ui.theme.HindSiliguriFontFamily
import com.example.ui.theme.MidnightBg
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.SurfaceGlass
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.fontFamilyForText

@Composable
fun ChatScreen(
    persona: CompanionPersona,
    messages: List<ChatMessage>,
    inputText: String,
    isGenerating: Boolean,
    streamingText: String,
    autoTtsEnabled: Boolean,
    languagePreference: LanguagePreference,
    isSpeaking: Boolean,
    isSynthesizingSpeech: Boolean = false,
    speakingMessageId: Long?,
    isDictating: Boolean,
    dictationPartial: String,
    errorBanner: String?,
    showMenuButton: Boolean,
    onOpenMenu: () -> Unit,
    onSelectPersona: (CompanionPersona) -> Unit,
    onInputChange: (String) -> Unit,
    onSend: (String?) -> Unit,
    onToggleDictation: () -> Unit,
    onToggleAutoTts: () -> Unit,
    onToggleMessageSpeak: (ChatMessage) -> Unit,
    onOpenLiveVoice: () -> Unit,
    onClearChat: () -> Unit,
    onRetry: () -> Unit,
    onDismissError: () -> Unit,
    onCopied: () -> Unit,
    onSpeakWelcome: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    var showClearDialog by remember { mutableStateOf(false) }

    LaunchedEffect(messages.size, isGenerating, streamingText.length) {
        val total = messages.size + if (isGenerating) 1 else 0
        if (total > 0) {
            listState.animateScrollToItem(total - 1)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MidnightBg)
    ) {
        AmbientSparkleBackdrop(
            accentStart = persona.accentStart,
            accentEnd = persona.accentEnd
        )

        Column(modifier = Modifier.fillMaxSize()) {
            // Glassmorphism Header
            ChatGlassHeader(
                persona = persona,
                autoTtsEnabled = autoTtsEnabled,
                showMenuButton = showMenuButton,
                hasMessages = messages.isNotEmpty(),
                onOpenMenu = onOpenMenu,
                onToggleAutoTts = onToggleAutoTts,
                onOpenLiveVoice = onOpenLiveVoice,
                onRequestClear = { showClearDialog = true }
            )

            // Quick Persona Switcher Strip on Compact/Mobile for instant jumping
            if (showMenuButton) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CompanionPersona.entries.forEach { p ->
                        val active = p == persona
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (active) p.accentStart.copy(alpha = 0.22f)
                                    else SurfaceCard.copy(alpha = 0.85f)
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (active) p.accentEnd.copy(alpha = 0.7f) else BorderSubtle,
                                    shape = RoundedCornerShape(50)
                                )
                                .clickable { onSelectPersona(p) }
                                .padding(start = 6.dp, end = 12.dp, top = 6.dp, bottom = 6.dp)
                                .testTag("chip_persona_${p.id}")
                        ) {
                            PersonaAvatar(persona = p, size = 24.dp, ringWidth = 1.dp)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = p.displayName,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (active) TextPrimary else TextSecondary
                            )
                        }
                    }
                }
            }

            // Conversation Body
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.TopCenter
            ) {
                if (messages.isEmpty() && !isGenerating) {
                    WelcomePersonaState(
                        persona = persona,
                        languagePreference = languagePreference,
                        onPromptClick = { onSend(it) },
                        onSpeakWelcome = onSpeakWelcome,
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 680.dp)
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 760.dp)
                    ) {
                        items(items = messages, key = { it.id }) { msg ->
                            MessageBubble(
                                message = msg,
                                persona = persona,
                                isSpeakingThis = isSpeaking && speakingMessageId == msg.id,
                                isSynthesizingThis = isSynthesizingSpeech && speakingMessageId == msg.id,
                                onToggleSpeak = { onToggleMessageSpeak(msg) },
                                onCopied = onCopied
                            )
                        }
                        if (isGenerating) {
                            item(key = "streaming_bubble") {
                                StreamingBubble(
                                    persona = persona,
                                    streamingText = streamingText
                                )
                            }
                        }
                    }
                }
            }

            // Transparent Error Banner
            AnimatedVisibility(visible = !errorBanner.isNullOrBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(ErrorContainerDark)
                        .border(1.dp, ErrorSoft.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                        .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp)
                ) {
                    Text(
                        text = errorBanner.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = ErrorSoft,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = {
                        onDismissError()
                        onRetry()
                    }) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            tint = TextPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.action_retry),
                            color = TextPrimary,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }

            // Dictation live preview strip
            AnimatedVisibility(
                visible = isDictating,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(AccentPink.copy(alpha = 0.14f))
                        .border(1.dp, AccentPink.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = AccentPink,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = dictationPartial.ifBlank { "শুনছি… কথা বলুন (পাঠাতে স্টপ বাটনে ট্যাপ করুন)" },
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = HindSiliguriFontFamily
                        ),
                        color = TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Input Composer
            ChatComposerBar(
                persona = persona,
                value = inputText,
                isGenerating = isGenerating,
                isDictating = isDictating,
                onValueChange = onInputChange,
                onSend = { onSend(null) },
                onToggleDictation = onToggleDictation
            )
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            containerColor = SurfaceElevated,
            titleContentColor = TextPrimary,
            textContentColor = TextSecondary,
            title = { Text(stringResource(R.string.chat_clear_title)) },
            text = { Text(stringResource(R.string.chat_clear_body, persona.displayName)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearDialog = false
                        onClearChat()
                    }
                ) {
                    Text(stringResource(R.string.action_clear), color = ErrorSoft)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text(stringResource(R.string.action_cancel), color = TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun ChatGlassHeader(
    persona: CompanionPersona,
    autoTtsEnabled: Boolean,
    showMenuButton: Boolean,
    hasMessages: Boolean,
    onOpenMenu: () -> Unit,
    onToggleAutoTts: () -> Unit,
    onOpenLiveVoice: () -> Unit,
    onRequestClear: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SurfaceGlass)
            .windowInsetsPadding(WindowInsets.statusBars)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 8.dp)
        ) {
            if (showMenuButton) {
                IconButton(
                    onClick = onOpenMenu,
                    modifier = Modifier.testTag("open_sidebar_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Menu,
                        contentDescription = stringResource(R.string.nav_menu_desc),
                        tint = TextPrimary
                    )
                }
            } else {
                Spacer(modifier = Modifier.width(10.dp))
            }

            PersonaAvatar(
                persona = persona,
                size = 38.dp,
                showOnlineDot = true,
                ringWidth = 2.dp
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = persona.displayName,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold
                        ),
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = persona.banglaName,
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = HindSiliguriFontFamily),
                        color = persona.accentEnd,
                        maxLines = 1
                    )
                }
                Text(
                    text = "${persona.voiceLabel} · ${persona.statusLine}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // TTS Briefing Toggle
            IconButton(
                onClick = onToggleAutoTts,
                modifier = Modifier.testTag("header_tts_toggle")
            ) {
                Icon(
                    imageVector = if (autoTtsEnabled) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff,
                    contentDescription = stringResource(
                        if (autoTtsEnabled) R.string.chat_tts_on_desc else R.string.chat_tts_off_desc
                    ),
                    tint = if (autoTtsEnabled) persona.accentEnd else TextSecondary
                )
            }

            // Live Voice Launch Button
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onOpenLiveVoice)
                    .testTag("header_live_voice_button")
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(
                                listOf(persona.accentStart, persona.accentEnd)
                            )
                        )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = stringResource(R.string.nav_live_voice),
                        tint = TextPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (hasMessages) {
                IconButton(
                    onClick = onRequestClear,
                    modifier = Modifier.testTag("header_clear_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteSweep,
                        contentDescription = stringResource(R.string.nav_new_chat),
                        tint = TextMuted
                    )
                }
            }
        }
        HorizontalDivider(color = BorderSubtle.copy(alpha = 0.85f))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WelcomePersonaState(
    persona: CompanionPersona,
    languagePreference: LanguagePreference,
    onPromptClick: (String) -> Unit,
    onSpeakWelcome: () -> Unit,
    modifier: Modifier = Modifier
) {
    val greeting = when (languagePreference) {
        LanguagePreference.ENGLISH -> persona.welcomeEn
        else -> persona.welcomeBn
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier.padding(horizontal = 22.dp, vertical = 16.dp)
    ) {
        PersonaAvatar(
            persona = persona,
            size = 96.dp,
            showOnlineDot = true,
            ringWidth = 3.dp
        )
        Spacer(modifier = Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = persona.accentEnd,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "${persona.displayName} • ${persona.banglaName}",
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontWeight = FontWeight.Bold,
                    brush = Brush.horizontalGradient(listOf(persona.accentStart, persona.accentEnd))
                )
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "${persona.roleLabel} · ${persona.roleBangla}",
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = HindSiliguriFontFamily),
            color = TextMuted,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(18.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(SurfaceCard.copy(alpha = 0.92f))
                .border(1.dp, BorderSubtle, RoundedCornerShape(20.dp))
                .padding(horizontal = 18.dp, vertical = 14.dp)
        ) {
            Text(
                text = greeting,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontFamily = fontFamilyForText(greeting)
                ),
                color = TextPrimary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(persona.accentStart.copy(alpha = 0.2f))
                .border(
                    1.dp,
                    Brush.horizontalGradient(listOf(persona.accentStart, persona.accentEnd)),
                    RoundedCornerShape(50)
                )
                .clickable(onClick = onSpeakWelcome)
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .testTag("welcome_speak_intro_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.VolumeUp,
                contentDescription = "Listen to introduction",
                tint = persona.accentEnd,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = if (languagePreference == LanguagePreference.ENGLISH) {
                    "Hear ${persona.displayName} introduce"
                } else {
                    "${persona.banglaName}-এর পরিচয় শুনুন"
                },
                style = MaterialTheme.typography.labelLarge.copy(fontFamily = HindSiliguriFontFamily),
                color = TextPrimary
            )
        }

        Spacer(modifier = Modifier.height(18.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            persona.quickPrompts.forEach { prompt ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(SurfaceElevated)
                        .border(
                            1.dp,
                            persona.accentStart.copy(alpha = 0.35f),
                            RoundedCornerShape(14.dp)
                        )
                        .clickable { onPromptClick(prompt) }
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Text(
                        text = prompt,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = fontFamilyForText(prompt)
                        ),
                        color = TextPrimary
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatComposerBar(
    persona: CompanionPersona,
    value: String,
    isGenerating: Boolean,
    isDictating: Boolean,
    onValueChange: (String) -> Unit,
    onSend: () -> Unit,
    onToggleDictation: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SurfaceGlass)
            .navigationBarsPadding()
            .imePadding()
    ) {
        HorizontalDivider(color = BorderSubtle.copy(alpha = 0.8f))
        Row(
            verticalAlignment = Alignment.Bottom,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 760.dp)
                .align(Alignment.CenterHorizontally)
                .padding(horizontal = 10.dp, vertical = 10.dp)
        ) {
            // Speech-to-Text Mic Button (48dp target)
            IconButton(
                onClick = onToggleDictation,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(
                        if (isDictating) AccentPink.copy(alpha = 0.25f) else SurfaceElevated
                    )
                    .testTag("mic_stt_button")
            ) {
                Icon(
                    imageVector = if (isDictating) Icons.Rounded.Stop else Icons.Rounded.Mic,
                    contentDescription = stringResource(
                        if (isDictating) R.string.chat_mic_stop_desc else R.string.chat_mic_desc
                    ),
                    tint = if (isDictating) AccentPink else TextSecondary
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            // Input Field Container
            Box(
                contentAlignment = Alignment.CenterStart,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(24.dp))
                    .background(SurfaceCard)
                    .border(
                        width = 1.dp,
                        color = if (value.isNotEmpty()) persona.accentStart.copy(alpha = 0.55f) else BorderBright,
                        shape = RoundedCornerShape(24.dp)
                    )
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = stringResource(R.string.chat_input_placeholder, persona.displayName),
                        style = MaterialTheme.typography.bodyLarge,
                        color = TextMuted
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        fontFamily = fontFamilyForText(value),
                        color = TextPrimary
                    ),
                    maxLines = 5,
                    cursorBrush = SolidColor(persona.accentEnd),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { if (value.isNotBlank()) onSend() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chat_input_field")
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            // Glowing Send Button (48dp target)
            val canSend = value.isNotBlank() && !isGenerating
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(
                        if (canSend) {
                            Brush.linearGradient(listOf(persona.accentStart, persona.accentEnd))
                        } else {
                            Brush.linearGradient(listOf(SurfaceElevated, SurfaceElevated))
                        }
                    )
                    .clickable(enabled = canSend, onClick = onSend)
                    .testTag("send_message_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Send,
                    contentDescription = stringResource(R.string.chat_send_desc),
                    tint = if (canSend) TextPrimary else TextMuted,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}
