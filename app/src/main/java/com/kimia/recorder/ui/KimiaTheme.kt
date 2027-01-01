package com.kimia.recorder.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * KIMIA design tokens.
 *
 * Product identity is a premium DARK gaming interface (the app is used
 * mid-game, often in a dark room): [KimiaTheme] therefore defaults to dark.
 * A complete light scheme is defined alongside so the design system is
 * themeable; pass `darkTheme = false` to preview it. Red is reserved
 * exclusively for "recording right now" so state is scannable at a glance.
 *
 * Performance notes (see docs/UI_OVERHAUL.md):
 *  - Brushes below are single static instances created once - applying them
 *    costs one draw each, no per-frame allocation.
 *  - "Glass" is faked with translucent fills + gradient hairline borders.
 *    Real backdrop blur (RenderEffect) is deliberately NOT used: it adds a
 *    full-screen offscreen pass and would compete with the encoder for GPU
 *    time on high-FPS recordings.
 */
object KimiaColors {
    val BgDeep = Color(0xFF070A10)
    val Bg = Color(0xFF0B0E14)
    val BgBottom = Color(0xFF140B26)
    val Surface = Color(0xFF121826)
    val SurfaceRaised = Color(0xFF1A2233)
    val Accent = Color(0xFF22D3EE)
    val AccentDim = Color(0xFF164E5E)
    val Violet = Color(0xFFA78BFA)
    val RecordingRed = Color(0xFFFF3B30)
    val Warning = Color(0xFFFFB020)
    val Success = Color(0xFF34D399)
    val TextMuted = Color(0xFF9AA7BD)
    val TextFaint = Color(0xFF64748B)
    val Outline = Color(0xFF2A364D)
}

/** Static multi-stop backdrop gradient (screen background). One draw call. */
val KimiaBackgroundBrush: Brush = Brush.verticalGradient(
    listOf(KimiaColors.BgDeep, KimiaColors.Bg, KimiaColors.BgBottom),
)

/** Static card fill gradient: raised top edge fading into the base surface. */
val KimiaCardBrush: Brush = Brush.verticalGradient(
    listOf(Color(0xFF1C2537), KimiaColors.Surface),
)

/** Static hairline gradient border for glass cards (white -> cyan -> white). */
val KimiaBorderBrush: Brush = Brush.horizontalGradient(
    listOf(Color(0x33FFFFFF), Color(0x2E22D3EE), Color(0x1AFFFFFF)),
)

/** Signature brand gradient (cyan -> violet -> pink). Static, one draw. */
val KimiaSignatureBrush: Brush = Brush.horizontalGradient(
    listOf(KimiaColors.Accent, KimiaColors.Violet, Color(0xFFF472B6)),
)

/** Spacing scale (dp). Screens should use these instead of ad-hoc values. */
object KimiaSpacing {
    val Screen = 20.dp
    val CardPadding = 16.dp
    val CardGap = 10.dp
    val SectionGap = 18.dp
    val ItemGap = 8.dp
}

/** Shape scale (corner radii). */
val KimiaShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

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
    outline = KimiaColors.Outline,
)

/**
 * Complete light counterpart of the dark scheme (token parity). The app
 * forces dark by default (product identity); this exists so the design
 * system is themeable and previewable, not as a user-facing mode switch.
 */
private val KimiaLightColors = lightColorScheme(
    primary = Color(0xFF0891B2),
    onPrimary = Color.White,
    secondary = Color(0xFF7C3AED),
    onSecondary = Color.White,
    background = Color(0xFFF4F7FB),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFE8EEF6),
    onSurfaceVariant = Color(0xFF475569),
    error = KimiaColors.RecordingRed,
    onError = Color.White,
    outline = Color(0xFFCBD5E1),
)

@Composable
fun KimiaTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) KimiaDarkColors else KimiaLightColors,
        typography = Typography(
            headlineMedium = Typography().headlineMedium.copy(
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.4).sp,
            ),
            headlineSmall = Typography().headlineSmall.copy(
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.4).sp,
            ),
        ),
        shapes = KimiaShapes,
        content = content,
    )
}
