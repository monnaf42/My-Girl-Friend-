package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.example.data.CompanionPersona
import com.example.voice.LiveSessionPhase
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Real-time glowing orbital waveform visualizer driven by live audio amplitude and phase.
 */
@Composable
fun VoiceVisualizer(
    persona: CompanionPersona,
    phase: LiveSessionPhase,
    amplitude: Float,
    modifier: Modifier = Modifier
) {
    val infinite = rememberInfiniteTransition(label = "voice_visualizer")
    val wavePhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wave_phase"
    )
    val breathe by infinite.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breathe"
    )

    val targetEnergy = when (phase) {
        LiveSessionPhase.SPEAKING -> 0.55f + amplitude * 0.45f
        LiveSessionPhase.LISTENING -> 0.25f + amplitude * 0.75f
        LiveSessionPhase.THINKING -> 0.35f
        LiveSessionPhase.CONNECTING -> 0.2f
        LiveSessionPhase.MUTED, LiveSessionPhase.IDLE -> 0.04f
    }
    val smoothEnergy by animateFloatAsState(
        targetValue = targetEnergy,
        animationSpec = tween(durationMillis = 160),
        label = "smooth_energy"
    )

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val baseRadius = size.minDimension * 0.26f

            // Outer ambient halo
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        persona.accentStart.copy(alpha = 0.30f * (0.4f + smoothEnergy)),
                        persona.accentEnd.copy(alpha = 0.14f * (0.4f + smoothEnergy)),
                        Color.Transparent
                    ),
                    center = center,
                    radius = size.minDimension * 0.50f
                ),
                radius = size.minDimension * 0.50f,
                center = center
            )

            // Secondary pulsing rings
            for (ringIdx in 1..2) {
                val expand = (0.14f * ringIdx + smoothEnergy * 0.22f) * breathe
                drawCircle(
                    brush = Brush.sweepGradient(
                        colors = listOf(
                            persona.accentStart.copy(alpha = 0.5f / ringIdx),
                            persona.accentEnd.copy(alpha = 0.6f / ringIdx),
                            persona.accentStart.copy(alpha = 0.5f / ringIdx)
                        ),
                        center = center
                    ),
                    radius = baseRadius * (1f + expand),
                    center = center,
                    style = Stroke(width = (2.5f - ringIdx * 0.7f).dp.toPx())
                )
            }

            // Radial audio equalizer bars
            val barCount = 48
            for (i in 0 until barCount) {
                val angle = (i.toFloat() / barCount) * (2f * PI.toFloat())
                val harmonic = (sin(angle * 4f + wavePhase * 2f) + cos(angle * 3f - wavePhase)) * 0.5f
                val normalized = (harmonic + 1f) * 0.5f
                val barLen = (6.dp.toPx() + normalized * 30.dp.toPx() * smoothEnergy)
                val innerR = baseRadius * 1.10f
                val outerR = innerR + barLen
                val start = Offset(
                    center.x + cos(angle) * innerR,
                    center.y + sin(angle) * innerR
                )
                val end = Offset(
                    center.x + cos(angle) * outerR,
                    center.y + sin(angle) * outerR
                )
                val barColor = if (i % 2 == 0) persona.accentStart else persona.accentEnd
                drawLine(
                    color = barColor.copy(alpha = 0.45f + 0.5f * normalized),
                    start = start,
                    end = end,
                    strokeWidth = 3.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }

        // Center persona avatar
        PersonaAvatar(
            persona = persona,
            size = 112.dp,
            ringWidth = 3.dp
        )
    }
}
