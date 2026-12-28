package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ColorMixPurpleContainer = androidx.compose.ui.graphics.Color(0xFF281947)
private val ColorMixPinkContainer = androidx.compose.ui.graphics.Color(0xFF3E1833)

private val MonnafDarkColorScheme = darkColorScheme(
    primary = AccentPurple,
    onPrimary = TextPrimary,
    primaryContainer = ColorMixPurpleContainer,
    onPrimaryContainer = AccentLavender,
    secondary = AccentPink,
    onSecondary = TextPrimary,
    secondaryContainer = ColorMixPinkContainer,
    onSecondaryContainer = AccentRose,
    tertiary = DoctorTeal,
    onTertiary = MidnightBg,
    background = MidnightBg,
    onBackground = TextPrimary,
    surface = SurfaceCard,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceElevated,
    onSurfaceVariant = TextSecondary,
    outline = BorderSubtle,
    outlineVariant = BorderBright,
    error = ErrorSoft,
    onError = MidnightBg,
    errorContainer = ErrorContainerDark,
    onErrorContainer = ErrorSoft
)

val MonnafShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun MonnafTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = MonnafDarkColorScheme,
        typography = MonnafTypography,
        shapes = MonnafShapes,
        content = content
    )
}
