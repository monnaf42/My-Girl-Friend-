package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.dp
import com.example.ui.theme.AccentPink
import com.example.ui.theme.AccentPurple
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private data class SparkleParticle(
    val xFraction: Float,
    val yFraction: Float,
    val sizeDp: Float,
    val phaseOffset: Float,
    val driftSpeed: Float,
    val isPink: Boolean
)

/**
 * Renders subtle ambient purple-pink radial glows and softly twinkling sparkle stars
 * behind the dark midnight Monnaf AI surface.
 */
@Composable
fun AmbientSparkleBackdrop(
    accentStart: Color = AccentPurple,
    accentEnd: Color = AccentPink,
    modifier: Modifier = Modifier
) {
    val particles = remember {
        val rng = Random(42)
        List(18) { i ->
            SparkleParticle(
                xFraction = rng.nextFloat(),
                yFraction = rng.nextFloat(),
                sizeDp = 1.6f + rng.nextFloat() * 2.4f,
                phaseOffset = rng.nextFloat() * (2f * PI.toFloat()),
                driftSpeed = 0.6f + rng.nextFloat() * 0.9f,
                isPink = i % 2 == 0
            )
        }
    }

    val infiniteTransition = rememberInfiniteTransition(label = "ambient_sparkles")
    val timePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 12_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "sparkle_phase"
    )

    Canvas(modifier = modifier.fillMaxSize()) {
        // Soft top-left & bottom-right ambient nebula glows
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(accentStart.copy(alpha = 0.14f), Color.Transparent),
                center = Offset(size.width * 0.15f, size.height * 0.08f),
                radius = size.minDimension * 0.85f
            ),
            radius = size.minDimension * 0.85f,
            center = Offset(size.width * 0.15f, size.height * 0.08f)
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(accentEnd.copy(alpha = 0.11f), Color.Transparent),
                center = Offset(size.width * 0.88f, size.height * 0.78f),
                radius = size.minDimension * 0.8f
            ),
            radius = size.minDimension * 0.8f,
            center = Offset(size.width * 0.88f, size.height * 0.78f)
        )

        // Subtle floating 4-point sparkles
        particles.forEach { p ->
            val twinkle = (sin(timePhase * p.driftSpeed + p.phaseOffset) + 1f) * 0.5f
            val alpha = 0.08f + twinkle * 0.34f
            val cx = size.width * p.xFraction
            val cy = (size.height * p.yFraction) + cos(timePhase + p.phaseOffset) * 8.dp.toPx()
            val radius = (p.sizeDp * (0.7f + twinkle * 0.55f)).dp.toPx()
            val color = (if (p.isPink) accentEnd else accentStart).copy(alpha = alpha)

            if (p.sizeDp > 2.8f) {
                val star = Path().apply {
                    moveTo(cx, cy - radius * 2.1f)
                    quadraticTo(cx, cy, cx + radius * 2.1f, cy)
                    quadraticTo(cx, cy, cx, cy + radius * 2.1f)
                    quadraticTo(cx, cy, cx - radius * 2.1f, cy)
                    quadraticTo(cx, cy, cx, cy - radius * 2.1f)
                    close()
                }
                drawPath(path = star, color = color)
            } else {
                drawCircle(color = color, radius = radius, center = Offset(cx, cy))
            }
        }
    }
}
