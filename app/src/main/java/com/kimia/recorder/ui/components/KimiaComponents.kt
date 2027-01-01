package com.kimia.recorder.ui.components

import android.provider.Settings
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kimia.recorder.ui.KimiaBorderBrush
import com.kimia.recorder.ui.KimiaCardBrush
import com.kimia.recorder.ui.KimiaColors
import com.kimia.recorder.ui.KimiaShapes

/**
 * Motion tokens. Every animation in the app is either:
 *  - state-transition only (finite, interruptible springs/tweens), or
 *  - the recording pulse (functional status feedback, one alpha draw).
 * Nothing animates continuously in the background while recording.
 *
 * Reduced motion: when the system animator scale is 0 ("remove animations"
 * accessibility setting), durations collapse to ~0 and springs stiffen.
 */
object KimiaMotion {
    fun screenFadeMs(reduced: Boolean): Int = if (reduced) 0 else 200
    fun screenSlideMs(reduced: Boolean): Int = if (reduced) 0 else 220

    /** Button press feedback: bouncy spring normally, stiff spring reduced. */
    fun pressSpec(reduced: Boolean): AnimationSpec<Float> =
        if (reduced) {
            spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessHigh)
        } else {
            spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow)
        }

    /** Shape/state morph: gentle overshoot normally, near-instant reduced. */
    fun <T> morphSpec(reduced: Boolean): AnimationSpec<T> =
        if (reduced) {
            tween(durationMillis = 1)
        } else {
            spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMedium)
        }

    fun colorSpec(reduced: Boolean): AnimationSpec<Color> =
        tween(durationMillis = if (reduced) 0 else 250, easing = FastOutSlowInEasing)
}

/** True when the user enabled "remove animations" (animator duration scale 0). */
@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        try {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        } catch (e: Exception) {
            false
        }
    }
}

/** Stable haptic helper: `val haptics = rememberKimiaHaptics()` then call it. */
@Composable
fun rememberKimiaHaptics(): (HapticFeedbackType) -> Unit {
    val hapticFeedback: HapticFeedback = LocalHapticFeedback.current
    return remember(hapticFeedback) {
        { type: HapticFeedbackType -> hapticFeedback.performHapticFeedback(type) }
    }
}

/**
 * Glass card: static vertical-gradient fill + gradient hairline border +
 * one soft elevation shadow. No backdrop blur (see KimiaTheme performance
 * note). The whole card is a single draw; content is a ColumnScope.
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = KimiaShapes.large,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val cardModifier = modifier
        .background(KimiaCardBrush, shape)
        .border(1.dp, KimiaBorderBrush, shape)
    val colors = CardDefaults.cardColors(containerColor = Color.Transparent)
    val elevation = CardDefaults.cardElevation(defaultElevation = 6.dp)
    if (onClick != null) {
        Card(
            onClick = onClick,
            shape = shape,
            colors = colors,
            elevation = elevation,
            modifier = cardModifier,
        ) {
            Column(content = content)
        }
    } else {
        Card(
            shape = shape,
            colors = colors,
            elevation = elevation,
            modifier = cardModifier,
        ) {
            Column(content = content)
        }
    }
}

/** Section heading with the signature accent bar. */
@Composable
fun KimiaSectionTitle(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.padding(bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(16.dp)
                .background(KimiaColors.Accent, KimiaShapes.extraSmall),
        )
        Spacer(Modifier.width(9.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Countdown progress ring. [remaining]/[total] drive a single finite sweep
 * animation per second tick (tween 450ms, interruptible); nothing animates
 * between ticks. Center shows the remaining seconds.
 */
@Composable
fun CountdownRing(
    remaining: Int,
    total: Int,
    reduced: Boolean,
    modifier: Modifier = Modifier,
) {
    val fraction = if (total > 0) (remaining.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
    val sweep by animateFloatAsState(
        targetValue = -360f * fraction,
        animationSpec = tween(
            durationMillis = if (reduced) 0 else 450,
            easing = FastOutSlowInEasing,
        ),
        label = "countdownSweep",
    )
    Box(modifier = modifier.size(150.dp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokeWidth = 10.dp.toPx()
            val inset = strokeWidth / 2f
            drawCircle(
                color = KimiaColors.AccentDim,
                radius = (size.minDimension - strokeWidth) / 2f,
                center = Offset(size.width / 2f, size.height / 2f),
                style = Stroke(width = strokeWidth),
            )
            drawArc(
                color = KimiaColors.Accent,
                startAngle = -90f,
                sweepAngle = sweep,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = androidx.compose.ui.geometry.Size(
                    size.width - strokeWidth,
                    size.height - strokeWidth,
                ),
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
            )
        }
        Text(
            text = remaining.toString(),
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 44.sp,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/**
 * Ambient backdrop: two static radial glows (cyan top-start, violet
 * bottom-end) over a faint dot grid. Drawn once per frame with no
 * animation and no per-frame allocation - pure decoration that never
 * competes with the encoder (same rule as the fake-glass cards).
 */
@Composable
fun KimiaGlowBackground(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0x3322D3EE), Color.Transparent),
                center = Offset(0f, 0f),
                radius = w * 0.75f,
            ),
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0x26A78BFA), Color.Transparent),
                center = Offset(w, h),
                radius = w * 0.85f,
            ),
        )
        val dotColor = Color(0x0DFFFFFF)
        val spacing = 30.dp.toPx()
        val dotRadius = 1.4.dp.toPx()
        var dx = spacing
        while (dx < w) {
            var dy = spacing
            while (dy < h) {
                drawCircle(color = dotColor, radius = dotRadius, center = Offset(dx, dy))
                dy += spacing
            }
            dx += spacing
        }
    }
}
