package com.example.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// Core Monnaf AI dark premium soft-glow palette
val MidnightBg = Color(0xFF0A0A12)
val DeepVoid = Color(0xFF06060B)
val SurfaceCard = Color(0xFF14141F)
val SurfaceElevated = Color(0xFF1B1B2B)
val SurfaceGlass = Color(0xCC14141F)
val BorderSubtle = Color(0xFF23233A)
val BorderBright = Color(0xFF35355A)

// Purple-Pink luminous accents
val AccentPurple = Color(0xFFA855F7)
val AccentViolet = Color(0xFF8B5CF6)
val AccentPink = Color(0xFFEC4899)
val AccentRose = Color(0xFFF472B6)
val AccentLavender = Color(0xFFC4B5FD)

// Persona-specific secondary glow accents
val DoctorTeal = Color(0xFF2DD4BF)
val DoctorBlue = Color(0xFF38BDF8)
val TeacherAmber = Color(0xFFFBBF24)
val TeacherIndigo = Color(0xFF818CF8)
val HelperEmerald = Color(0xFF34D399)
val HelperCyan = Color(0xFF22D3EE)

// Typography & contrast-safe ink colors
val TextPrimary = Color(0xFFF4F3FA)
val TextSecondary = Color(0xFFB3B0CC)
val TextMuted = Color(0xFF7B7898)
val ErrorSoft = Color(0xFFFF6B8A)
val ErrorContainerDark = Color(0xFF3A1624)
val SuccessSoft = Color(0xFF34D399)

// Shared gradients
val PrimaryGlowBrush = Brush.linearGradient(
    colors = listOf(AccentPurple, AccentPink)
)

val SoftGlowHorizontalBrush = Brush.horizontalGradient(
    colors = listOf(AccentLavender, AccentPink)
)

val AmbientRadialPurple = Brush.radialGradient(
    colors = listOf(AccentPurple.copy(alpha = 0.22f), Color.Transparent)
)

val AmbientRadialPink = Brush.radialGradient(
    colors = listOf(AccentPink.copy(alpha = 0.18f), Color.Transparent)
)
