package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.CompanionPersona
import com.example.ui.LiveVoiceUiState
import com.example.ui.components.AmbientSparkleBackdrop
import com.example.ui.components.VoiceVisualizer
import com.example.ui.theme.BorderBright
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.DeepVoid
import com.example.ui.theme.ErrorSoft
import com.example.ui.theme.HindSiliguriFontFamily
import com.example.ui.theme.SuccessSoft
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.fontFamilyForText
import com.example.voice.LiveSessionPhase

@Composable
fun LiveVoiceOverlay(
    persona: CompanionPersona,
    state: LiveVoiceUiState,
    liveAmplitude: Float,
    hasMicPermission: Boolean,
    isSpeechDetected: Boolean = false,
    noMicSignal: Boolean = false,
    isSynthesizingSpeech: Boolean = false,
    onRequestMicPermission: () -> Unit,
    onSwitchPersona: (CompanionPersona) -> Unit,
    onToggleMute: () -> Unit,
    onInterruptOrSendNow: () -> Unit = {},
    onReplayIntro: () -> Unit = {},
    onSendTextPrompt: (String) -> Unit = {},
    onEndSession: () -> Unit
) {
    BackHandler(onBack = onEndSession)

    var showTypeBar by remember { mutableStateOf(false) }
    var typedDraft by remember { mutableStateOf("") }

    val statusText = when {
        state.phase == LiveSessionPhase.CONNECTING -> stringResource(R.string.live_status_connecting)
        state.phase == LiveSessionPhase.SPEAKING && isSynthesizingSpeech -> "${persona.banglaName} কথা বলার জন্য প্রস্তুত হচ্ছে…"
        state.phase == LiveSessionPhase.SPEAKING -> "${persona.banglaName} কথা বলছে…"
        state.phase == LiveSessionPhase.THINKING -> "ভেবে উত্তর দিচ্ছে…"
        state.phase == LiveSessionPhase.LISTENING && isSpeechDetected -> "আপনার কথা শুনছি! (Hearing you…)"
        state.phase == LiveSessionPhase.LISTENING -> "শুনছি… এখন কথা বলুন"
        state.phase == LiveSessionPhase.MUTED -> stringResource(R.string.live_status_muted)
        else -> stringResource(R.string.live_status_ended)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(DeepVoid)
    ) {
        AmbientSparkleBackdrop(
            accentStart = persona.accentStart,
            accentEnd = persona.accentEnd
        )

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp, vertical = 12.dp)
        ) {
            // Mode Badge + Replay Intro chip
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(SurfaceCard.copy(alpha = 0.9f))
                        .border(1.dp, BorderSubtle, RoundedCornerShape(50))
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Waves,
                        contentDescription = null,
                        tint = if (state.usingNativeWebSocket) SuccessSoft else persona.accentEnd,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (state.usingNativeWebSocket) {
                            "Gemini Live • Full-Duplex"
                        } else {
                            "Live Voice • ${persona.liveVoiceName}"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary
                    )
                }

                if (!state.usingNativeWebSocket) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(SurfaceElevated)
                            .border(1.dp, persona.accentStart.copy(alpha = 0.5f), RoundedCornerShape(50))
                            .clickable(onClick = onReplayIntro)
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                            .testTag("live_replay_intro_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RecordVoiceOver,
                            contentDescription = "Replay introduction",
                            tint = persona.accentEnd,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "পরিচয়",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = HindSiliguriFontFamily),
                            color = TextPrimary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Quick Persona Switcher Chips
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                CompanionPersona.entries.forEach { p ->
                    val selected = p == persona
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(
                                if (selected) {
                                    Brush.linearGradient(listOf(p.accentStart, p.accentEnd))
                                } else {
                                    Brush.linearGradient(listOf(SurfaceElevated, SurfaceElevated))
                                }
                            )
                            .clickable { onSwitchPersona(p) }
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = p.displayName,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) TextPrimary else TextSecondary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.weight(0.5f))

            if (!hasMicPermission) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .widthIn(max = 360.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(SurfaceCard)
                        .border(1.dp, BorderSubtle, RoundedCornerShape(22.dp))
                        .padding(24.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = null,
                        tint = persona.accentEnd,
                        modifier = Modifier.size(40.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.live_perm_needed),
                        style = MaterialTheme.typography.bodyLarge,
                        color = TextPrimary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(
                        onClick = onRequestMicPermission,
                        colors = ButtonDefaults.buttonColors(containerColor = persona.accentStart)
                    ) {
                        Text(stringResource(R.string.live_grant_permission), color = TextPrimary)
                    }
                }
            } else {
                // Hero Orbital Waveform Visualizer
                VoiceVisualizer(
                    persona = persona,
                    phase = state.phase,
                    amplitude = liveAmplitude,
                    modifier = Modifier.size(250.dp)
                )

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = "${persona.displayName} • ${persona.banglaName}",
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontFamily = HindSiliguriFontFamily,
                        brush = Brush.horizontalGradient(listOf(persona.accentStart, persona.accentEnd))
                    )
                )
                Spacer(modifier = Modifier.height(4.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    if (isSynthesizingSpeech && state.phase == LiveSessionPhase.SPEAKING) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = persona.accentEnd
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    } else if (state.phase == LiveSessionPhase.SPEAKING) {
                        Icon(
                            imageVector = Icons.Rounded.VolumeUp,
                            contentDescription = null,
                            tint = persona.accentEnd,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = HindSiliguriFontFamily),
                        color = when {
                            state.phase == LiveSessionPhase.MUTED -> ErrorSoft
                            isSpeechDetected -> SuccessSoft
                            else -> TextSecondary
                        }
                    )
                }

                // Live Mic Level Bar while listening
                if (state.phase == LiveSessionPhase.LISTENING) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Box(
                        modifier = Modifier
                            .width(180.dp)
                            .height(6.dp)
                            .clip(RoundedCornerShape(50))
                            .background(SurfaceElevated)
                    ) {
                        val barFraction = liveAmplitude.coerceIn(0.04f, 1f)
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(barFraction)
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (isSpeechDetected) {
                                        Brush.horizontalGradient(listOf(SuccessSoft, persona.accentEnd))
                                    } else {
                                        Brush.horizontalGradient(listOf(persona.accentStart, persona.accentEnd))
                                    }
                                )
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Live Transcript Cards
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 520.dp)
                ) {
                    if (state.userTranscript.isNotBlank()) {
                        Text(
                            text = "“${state.userTranscript}”",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontFamily = fontFamilyForText(state.userTranscript)
                            ),
                            color = TextMuted,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (state.assistantTranscript.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(SurfaceCard.copy(alpha = 0.88f))
                                .border(1.dp, BorderSubtle, RoundedCornerShape(18.dp))
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                        ) {
                            Text(
                                text = state.assistantTranscript,
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontFamily = fontFamilyForText(state.assistantTranscript)
                                ),
                                color = TextPrimary,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    if (noMicSignal && state.phase == LiveSessionPhase.LISTENING) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(ErrorSoft.copy(alpha = 0.14f))
                                .border(1.dp, ErrorSoft.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                                .clickable { showTypeBar = true }
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = "মাইক্রোফোনে কোনো শব্দ আসছে না! ফোনে/ইমুলেটরে মাইক চালু আছে কি না দেখুন, অথবা এখানে ট্যাপ করে লিখে কথা বলুন।",
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = HindSiliguriFontFamily),
                                color = ErrorSoft,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    if (!state.error.isNullOrBlank()) {
                        Text(
                            text = state.error,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = HindSiliguriFontFamily),
                            color = ErrorSoft,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.weight(0.9f))

            // Optional Quick Type Bar (lets users test voice replies even when mic is unavailable/muted)
            AnimatedVisibility(visible = showTypeBar && !state.usingNativeWebSocket) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 520.dp)
                        .padding(bottom = 12.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(SurfaceCard)
                        .border(1.dp, BorderBright, RoundedCornerShape(24.dp))
                        .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp)
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        if (typedDraft.isEmpty()) {
                            Text(
                                text = "${persona.banglaName}-কে কিছু লিখে বলুন…",
                                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = HindSiliguriFontFamily),
                                color = TextMuted
                            )
                        }
                        BasicTextField(
                            value = typedDraft,
                            onValueChange = { typedDraft = it },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                fontFamily = fontFamilyForText(typedDraft),
                                color = TextPrimary
                            ),
                            cursorBrush = SolidColor(persona.accentEnd),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(
                                onSend = {
                                    if (typedDraft.isNotBlank()) {
                                        onSendTextPrompt(typedDraft)
                                        typedDraft = ""
                                    }
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("live_type_input")
                        )
                    }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(persona.accentStart, persona.accentEnd)))
                            .clickable(enabled = typedDraft.isNotBlank()) {
                                onSendTextPrompt(typedDraft)
                                typedDraft = ""
                            }
                            .testTag("live_type_send")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = "Send",
                            tint = TextPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            // Controls Row
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(bottom = 8.dp)
            ) {
                ControlCircle(
                    icon = if (state.isMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                    label = if (state.isMuted) "Unmute" else "Mute",
                    bg = if (state.isMuted) ErrorSoft.copy(alpha = 0.22f) else SurfaceElevated,
                    tint = if (state.isMuted) ErrorSoft else TextPrimary,
                    borderColor = if (state.isMuted) ErrorSoft else BorderSubtle,
                    enabled = hasMicPermission,
                    onClick = onToggleMute,
                    tag = "live_mute_button"
                )

                if (!state.usingNativeWebSocket) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(68.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.linearGradient(listOf(persona.accentStart, persona.accentEnd))
                                )
                                .clickable(enabled = hasMicPermission, onClick = onInterruptOrSendNow)
                                .testTag("live_interrupt_button")
                        ) {
                            Icon(
                                imageVector = if (state.phase == LiveSessionPhase.SPEAKING) Icons.Rounded.Mic else Icons.Rounded.Waves,
                                contentDescription = "Send or interrupt",
                                tint = TextPrimary,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (state.phase == LiveSessionPhase.SPEAKING) "Interrupt" else "Send now",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                    }

                    ControlCircle(
                        icon = Icons.Rounded.Keyboard,
                        label = "Type",
                        bg = if (showTypeBar) persona.accentStart.copy(alpha = 0.25f) else SurfaceElevated,
                        tint = if (showTypeBar) persona.accentEnd else TextPrimary,
                        borderColor = if (showTypeBar) persona.accentEnd else BorderSubtle,
                        enabled = true,
                        onClick = { showTypeBar = !showTypeBar },
                        tag = "live_type_toggle"
                    )
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(ErrorSoft)
                            .clickable(onClick = onEndSession)
                            .testTag("live_end_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CallEnd,
                            contentDescription = stringResource(R.string.live_end_desc),
                            tint = DeepVoid,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "End",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }
            }
        }
    }
}

@Composable
private fun ControlCircle(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    bg: androidx.compose.ui.graphics.Color,
    tint: androidx.compose.ui.graphics.Color,
    borderColor: androidx.compose.ui.graphics.Color,
    enabled: Boolean,
    onClick: () -> Unit,
    tag: String
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(bg)
                .border(1.dp, borderColor, CircleShape)
                .clickable(enabled = enabled, onClick = onClick)
                .testTag(tag)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted
        )
    }
}
