package com.example.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.CompanionPersona
import com.example.ui.LiveVoiceUiState
import com.example.ui.components.AmbientSparkleBackdrop
import com.example.ui.components.VoiceVisualizer
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.DeepVoid
import com.example.ui.theme.ErrorSoft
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
    onRequestMicPermission: () -> Unit,
    onSwitchPersona: (CompanionPersona) -> Unit,
    onToggleMute: () -> Unit,
    onInterruptOrSendNow: () -> Unit = {},
    onEndSession: () -> Unit
) {
    BackHandler(onBack = onEndSession)

    val statusText = when (state.phase) {
        LiveSessionPhase.CONNECTING -> stringResource(R.string.live_status_connecting)
        LiveSessionPhase.LISTENING -> stringResource(R.string.live_status_listening)
        LiveSessionPhase.THINKING -> stringResource(R.string.live_status_thinking)
        LiveSessionPhase.SPEAKING -> stringResource(R.string.live_status_speaking)
        LiveSessionPhase.MUTED -> stringResource(R.string.live_status_muted)
        LiveSessionPhase.IDLE -> stringResource(R.string.live_status_ended)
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
                .padding(horizontal = 20.dp, vertical = 14.dp)
        ) {
            // Mode Badge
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
                        "Gemini Live • Full-Duplex Audio"
                    } else {
                        "Live Voice • Hands-Free Gemini"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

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

            Spacer(modifier = Modifier.weight(0.6f))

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
                    modifier = Modifier.size(270.dp)
                )

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = persona.displayName,
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontWeight = FontWeight.Bold,
                        brush = Brush.horizontalGradient(listOf(persona.accentStart, persona.accentEnd))
                    )
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (state.phase == LiveSessionPhase.MUTED) ErrorSoft else TextSecondary
                )

                Spacer(modifier = Modifier.height(20.dp))

                // Live Transcript Cards
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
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
                    if (!state.error.isNullOrBlank()) {
                        Text(
                            text = state.error,
                            style = MaterialTheme.typography.bodySmall,
                            color = ErrorSoft,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            // Controls Row
            Row(
                horizontalArrangement = Arrangement.spacedBy(22.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(bottom = 12.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(60.dp)
                        .clip(CircleShape)
                        .background(if (state.isMuted) ErrorSoft.copy(alpha = 0.22f) else SurfaceElevated)
                        .border(
                            1.dp,
                            if (state.isMuted) ErrorSoft else BorderSubtle,
                            CircleShape
                        )
                        .clickable(enabled = hasMicPermission, onClick = onToggleMute)
                        .testTag("live_mute_button")
                ) {
                    Icon(
                        imageVector = if (state.isMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                        contentDescription = stringResource(R.string.live_mute_desc),
                        tint = if (state.isMuted) ErrorSoft else TextPrimary,
                        modifier = Modifier.size(24.dp)
                    )
                }

                // Instant Send / Interrupt button for zero-delay conversation turns
                if (!state.usingNativeWebSocket) {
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
                }

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(60.dp)
                        .clip(CircleShape)
                        .background(ErrorSoft)
                        .clickable(onClick = onEndSession)
                        .testTag("live_end_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CallEnd,
                        contentDescription = stringResource(R.string.live_end_desc),
                        tint = DeepVoid,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
        }
    }
}
