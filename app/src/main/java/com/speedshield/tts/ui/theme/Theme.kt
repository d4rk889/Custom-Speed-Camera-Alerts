package com.speedshield.tts.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val NavyDark = Color(0xFF0B1120)
val SlateSurface = Color(0xFF151F32)
val SlateCard = Color(0xFF1E293B)
val CyanAccent = Color(0xFF38BDF8)
val AmberWarn = Color(0xFFF59E0B)
val RedDanger = Color(0xFFEF4444)
val EmeraldSafe = Color(0xFF10B981)
val TextPrimary = Color(0xFFF8FAFC)
val TextSecondary = Color(0xFF94A3B8)

private val AutomotiveDarkScheme = darkColorScheme(
    primary = CyanAccent,
    onPrimary = NavyDark,
    secondary = AmberWarn,
    onSecondary = NavyDark,
    tertiary = EmeraldSafe,
    error = RedDanger,
    background = NavyDark,
    onBackground = TextPrimary,
    surface = SlateSurface,
    onSurface = TextPrimary,
    surfaceVariant = SlateCard,
    onSurfaceVariant = TextSecondary
)

@Composable
fun SpeedShieldTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AutomotiveDarkScheme,
        content = content
    )
}
