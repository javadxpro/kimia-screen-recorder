package com.kimia.recorder.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * KIMIA dark gaming theme. Always dark (the brief's dark gaming-oriented
 * interface), with a single cyan performance accent and an unmistakable red
 * reserved exclusively for "recording right now".
 */
object KimiaColors {
    val Bg = Color(0xFF0B0E14)
    val Surface = Color(0xFF121826)
    val SurfaceRaised = Color(0xFF1A2233)
    val Accent = Color(0xFF22D3EE)
    val AccentDim = Color(0xFF164E5E)
    val Violet = Color(0xFFA78BFA)
    val RecordingRed = Color(0xFFFF3B30)
    val TextMuted = Color(0xFF9AA7BD)
    val TextFaint = Color(0xFF64748B)
}

private val KimiaDarkColors = darkColorScheme(
    primary = KimiaColors.Accent,
    onPrimary = Color(0xFF04222B),
    secondary = KimiaColors.Violet,
    onSecondary = Color(0xFF1E1040),
    background = KimiaColors.Bg,
    onBackground = Color(0xFFF1F5F9),
    surface = KimiaColors.Surface,
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = KimiaColors.SurfaceRaised,
    onSurfaceVariant = KimiaColors.TextMuted,
    error = KimiaColors.RecordingRed,
    onError = Color.White,
    outline = Color(0xFF2A364D),
)

private val KimiaShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
)

@Composable
fun KimiaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = KimiaDarkColors,
        typography = Typography(),
        shapes = KimiaShapes,
        content = content,
    )
}
