package com.kimia.recorder.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import com.kimia.recorder.ui.components.CountdownRing
import com.kimia.recorder.ui.components.GlassCard
import com.kimia.recorder.ui.components.KimiaMotion
import com.kimia.recorder.ui.components.KimiaSectionTitle
import com.kimia.recorder.ui.components.rememberKimiaHaptics
import com.kimia.recorder.ui.components.rememberReducedMotion
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kimia.recorder.R
import com.kimia.recorder.core.model.AudioMode
import com.kimia.recorder.core.model.RecorderPhase
import com.kimia.recorder.core.model.RecorderUiState
import com.kimia.recorder.core.model.RecordingProfile
import com.kimia.recorder.core.settings.RecorderSettingsData
import com.kimia.recorder.perf.DegradationLevel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: RecorderUiState,
    settings: RecorderSettingsData,
    onStartClick: () -> Unit,
    onStopClick: () -> Unit,
    onPauseToggle: () -> Unit,
    onProfileSelected: (RecordingProfile) -> Unit,
    onViewLastRecording: () -> Unit,
    recordings: List<RecordingItem> = emptyList(),
    onOpenRecordings: () -> Unit = {},
    onRefreshRecordings: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val recording = state.phase == RecorderPhase.RECORDING
    val paused = state.phase == RecorderPhase.PAUSED
    val countingDown = state.phase == RecorderPhase.COUNTDOWN
    val active = recording || paused
    val stats = state.stats

    // Keep the recent-recordings strip fresh on entry and after each save.
    LaunchedEffect(Unit, state.lastOutputName) { onRefreshRecordings() }
    // Before the first segment, LiveStats carries no audio info: show the
    // configured mode instead of the placeholder default.
    val audioText = if (stats.width > 0) stats.audioStatus else audioModeLabel(settings.audioMode)

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
    ) {
        Spacer(Modifier.height(20.dp))

        // Header: brand + status pill (uses start/end padding only, so the
        // layout mirrors correctly under RTL locales such as Persian).
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Brand mark: signature-gradient tile with a play glyph.
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .background(KimiaSignatureBrush, RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.PlayArrow,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(24.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineSmall.copy(brush = KimiaSignatureBrush),
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = stringResource(R.string.app_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            StatusPill(state.phase)
        }

        // Local capture: smart casts do not apply to public properties
        // declared in another module.
        val errorMessage = state.errorMessage
        if (errorMessage != null) {
            Spacer(Modifier.height(14.dp))
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.16f),
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = errorMessage,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(14.dp),
                )
            }
        }

        Spacer(Modifier.height(26.dp))

        // Elapsed timer (tabular mono so digits do not jitter); during the
        // pre-record countdown a finite progress ring replaces the number.
        if (countingDown) {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                CountdownRing(
                    remaining = state.countdownRemaining,
                    total = state.countdownTotal,
                    reduced = rememberReducedMotion(),
                )
            }
        } else {
            Text(
                text = Formatters.elapsed(stats.elapsedUs),
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 52.sp,
                color = if (recording) KimiaColors.RecordingRed else MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Text(
            text = state.configSummary ?: settingsSummary(settings),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        if (state.segmentIndex > 1) {
            Text(
                text = "${stringResource(R.string.segment_label)} ${state.segmentIndex}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Spacer(Modifier.height(22.dp))

        // Primary record control.
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            RecordButton(
                active = active || countingDown,
                paused = paused,
                onClick = { if (active || countingDown) onStopClick() else onStartClick() },
            )
        }

        Spacer(Modifier.height(14.dp))
        Text(
            text = stringResource(
                when (state.phase) {
                    RecorderPhase.RECORDING -> R.string.status_recording
                    RecorderPhase.PAUSED -> R.string.status_paused
                    RecorderPhase.STARTING -> R.string.status_starting
                    RecorderPhase.STOPPING -> R.string.status_stopping
                    RecorderPhase.ERROR -> R.string.status_error
                    RecorderPhase.COUNTDOWN -> R.string.status_countdown
                    RecorderPhase.IDLE -> R.string.status_idle
                },
            ),
            style = MaterialTheme.typography.titleMedium,
            color = if (recording) KimiaColors.RecordingRed else MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )

        if (active) {
            Spacer(Modifier.height(12.dp))
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                OutlinedButton(onClick = onPauseToggle) {
                    Text(
                        text = stringResource(
                            if (paused) R.string.rec_resume else R.string.rec_pause,
                        ),
                    )
                }
            }
        }

        Spacer(Modifier.height(24.dp))

        // Profile quick-select: editorial mini-cards (index numerals +
        // signature selection bar) instead of stock filter chips.
        val profileHaptics = rememberKimiaHaptics()
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RecordingProfile.PRESETS.forEachIndexed { index, profile ->
                val selected = settings.profileId == profile.id
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .height(86.dp)
                        .background(KimiaCardBrush, RoundedCornerShape(16.dp))
                        .border(
                            if (selected) 1.5.dp else 1.dp,
                            if (selected) KimiaColors.Accent else KimiaColors.Outline,
                            RoundedCornerShape(16.dp),
                        )
                        .clickable {
                            profileHaptics(HapticFeedbackType.LongPress)
                            onProfileSelected(profile)
                        }
                        .padding(10.dp),
                ) {
                    Text(
                        text = "%02d".format(index + 1),
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp,
                        color = if (selected) KimiaColors.Accent else KimiaColors.TextFaint,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(profileNameRes(profile.id)),
                        fontSize = 12.sp,
                        lineHeight = 14.sp,
                        maxLines = 2,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                        color = if (selected) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    Spacer(Modifier.weight(1f))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .background(
                                if (selected) KimiaSignatureBrush else KimiaColors.Outline,
                                RoundedCornerShape(2.dp),
                            ),
                    )
                }
            }
        }
        if (settings.profileId == "custom") {
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.profile_custom),
                style = MaterialTheme.typography.bodySmall,
                color = KimiaColors.Accent,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Spacer(Modifier.height(20.dp))
        KimiaSectionTitle(text = stringResource(R.string.home_live_stats))

        // Measured stats. Recording FPS is the recorder's output rate; game
        // FPS is explicitly unavailable (see note below) - never faked.
        StatRow(
            StatCardData(stringResource(R.string.stat_resolution),
                if (stats.width > 0) "${stats.width}×${stats.height}" else "—"),
            StatCardData(stringResource(R.string.stat_recording_fps),
                if (stats.targetFps > 0) "${Formatters.fps(stats.recordingFps)} / ${stats.targetFps}" else Formatters.fps(stats.recordingFps)),
        )
        StatRow(
            StatCardData(stringResource(R.string.stat_bitrate),
                "${Formatters.mbps(stats.currentBitrateBps)} / ${Formatters.mbps(stats.targetBitrateBps)} Mbps"),
            StatCardData(stringResource(R.string.stat_codec),
                stats.codecLabel.ifEmpty { settings.codec.label }),
        )
        StatRow(
            StatCardData(stringResource(R.string.stat_audio), audioText),
            StatCardData(stringResource(R.string.stat_storage_free),
                Formatters.storageMb(stats.freeStorageMb)),
        )
        StatRow(
            StatCardData(stringResource(R.string.stat_thermal), thermalLabel(stats.thermalStatus)),
            StatCardData(stringResource(R.string.stat_encoder_latency),
                Formatters.latencyMs(stats.encoderLatencyMs)),
        )
        StatRow(
            StatCardData(stringResource(R.string.stat_cpu), Formatters.percent(stats.cpuPercentTotal)),
            StatCardData(stringResource(R.string.stat_memory), Formatters.memoryMb(stats.rssMb)),
        )
        StatRow(
            StatCardData(stringResource(R.string.stat_dropped), "${stats.droppedFramesEstimate}"),
            StatCardData(stringResource(R.string.stat_file_size), Formatters.fileMb(stats.bytesWritten)),
        )
        StatRow(
            StatCardData(stringResource(R.string.stat_game_fps),
                stringResource(R.string.game_fps_unavailable)),
            StatCardData(
                stringResource(R.string.diag_pressure),
                "${stats.pressureScore.toInt()} · ${stats.degradationLevel.name}",
            ),
        )

        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.home_game_fps_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(18.dp))
        val lastOutputName = state.lastOutputName
        if (lastOutputName != null) {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = lastOutputName,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(onClick = onViewLastRecording) {
                        Text(stringResource(R.string.btn_view_recording))
                    }
                }
            }
        } else {
            Text(
                text = stringResource(R.string.home_no_recording_yet),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (recordings.isNotEmpty()) {
            Spacer(Modifier.height(18.dp))
            KimiaSectionTitle(text = stringResource(R.string.recent_recordings))
            recordings.take(3).forEach { item ->
                GlassCard(
                    onClick = onOpenRecordings,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .background(KimiaSignatureBrush, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Filled.PlayArrow,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(17.dp),
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = item.name,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = Formatters.fileMb(item.sizeBytes),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                TextButton(onClick = onOpenRecordings) {
                    Text(stringResource(R.string.view_all_recordings))
                }
            }
        }

        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun StatusPill(phase: RecorderPhase) {
    val (color, labelRes) = when (phase) {
        RecorderPhase.RECORDING -> KimiaColors.RecordingRed to R.string.status_recording
        RecorderPhase.PAUSED -> Color(0xFFFFB020) to R.string.status_paused
        RecorderPhase.COUNTDOWN -> KimiaColors.Accent to R.string.status_countdown
        RecorderPhase.STARTING, RecorderPhase.STOPPING -> KimiaColors.Accent to R.string.status_starting
        RecorderPhase.ERROR -> KimiaColors.RecordingRed to R.string.status_error
        RecorderPhase.IDLE -> KimiaColors.TextMuted to R.string.status_idle
    }
    Surface(
        shape = CircleShape,
        color = color.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.55f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(color, CircleShape),
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text = stringResource(labelRes),
                style = MaterialTheme.typography.labelMedium,
                color = color,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun RecordButton(active: Boolean, paused: Boolean, onClick: () -> Unit) {
    val reduced = rememberReducedMotion()
    val haptics = rememberKimiaHaptics()
    val ringTarget = if (active) KimiaColors.RecordingRed else KimiaColors.Accent
    val ringColor by animateColorAsState(
        targetValue = ringTarget,
        animationSpec = KimiaMotion.colorSpec(reduced),
        label = "ringColor",
    )
    val fillColor by animateColorAsState(
        targetValue = if (active) KimiaColors.RecordingRed else Color.Transparent,
        animationSpec = KimiaMotion.colorSpec(reduced),
        label = "fillColor",
    )
    // Functional status pulse only: one alpha value on one border draw while
    // recording; static ring in every other state (and under reduced motion).
    val infinite = rememberInfiniteTransition(label = "recordPulse")
    val pulseAlpha by infinite.animateFloat(
        initialValue = if (reduced) 1f else 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "pulseAlpha",
    )
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.93f else 1f,
        animationSpec = KimiaMotion.pressSpec(reduced),
        label = "pressScale",
    )
    // Circle (idle) morphs to a rounded square (recording): a single
    // interruptible spring on state change, never a continuous animation.
    val cornerPercent by animateIntAsState(
        targetValue = if (active) 22 else 50,
        animationSpec = KimiaMotion.morphSpec(reduced),
        label = "cornerMorph",
    )
    val description = stringResource(if (active) R.string.rec_stop else R.string.rec_start)
    val glowBrush = remember(ringColor) {
        Brush.radialGradient(
            colors = listOf(ringColor.copy(alpha = 0.26f), Color.Transparent),
        )
    }

    Box(
        modifier = Modifier
            .size(178.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .border(3.dp, ringColor.copy(alpha = if (active) pulseAlpha else 1f), CircleShape)
            .semantics {
                this.role = Role.Button
                this.contentDescription = description
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClickLabel = description,
            ) {
                haptics(HapticFeedbackType.LongPress)
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        // Soft static halo behind the button (one radial draw; the brush
        // is remembered per ring color, so no per-frame allocation).
        Box(
            modifier = Modifier
                .size(168.dp)
                .background(glowBrush, CircleShape),
        )
        Box(
            modifier = Modifier
                .size(118.dp)
                .background(fillColor, RoundedCornerShape(percent = cornerPercent))
                .border(2.dp, ringColor, RoundedCornerShape(percent = cornerPercent))
                .alpha(if (paused) 0.55f else 1f),
            contentAlignment = Alignment.Center,
        ) {
            if (active) {
                Box(
                    Modifier
                        .size(34.dp)
                        .background(Color.White, RoundedCornerShape(6.dp)),
                )
            } else {
                Box(
                    Modifier
                        .size(44.dp)
                        .background(KimiaColors.RecordingRed, CircleShape),
                )
            }
        }
    }
}

private data class StatCardData(val label: String, val value: String)

@Composable
private fun StatRow(left: StatCardData, right: StatCardData) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        StatCard(left, Modifier.weight(1f))
        StatCard(right, Modifier.weight(1f))
    }
}

@Composable
private fun StatCard(data: StatCardData, modifier: Modifier = Modifier) {
    GlassCard(modifier = modifier.height(78.dp)) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(34.dp)
                    .background(KimiaSignatureBrush, RoundedCornerShape(2.dp)),
            )
            Spacer(Modifier.width(10.dp))
            Column(verticalArrangement = Arrangement.Center) {
                Text(
                    text = data.label.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = data.value,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun settingsSummary(settings: RecorderSettingsData): String {
    val res = stringResource(
        when (settings.resolutionPreset.name) {
            "DEVICE" -> R.string.resolution_device
            "P1080" -> R.string.resolution_1080p
            "P720" -> R.string.resolution_720p
            else -> R.string.resolution_480p
        },
    )
    return "$res · ${settings.fps}fps · ${Formatters.mbps(settings.bitrateBps)} Mbps · ${settings.codec.label}"
}

fun profileNameRes(profileId: String): Int = when (profileId) {
    "performance" -> R.string.profile_performance
    "balanced" -> R.string.profile_balanced
    "gaming" -> R.string.profile_gaming
    "quality" -> R.string.profile_quality
    else -> R.string.profile_custom
}

@Composable
fun audioModeLabel(mode: AudioMode): String = stringResource(
    when (mode) {
        AudioMode.OFF -> R.string.audio_off
        AudioMode.MICROPHONE -> R.string.audio_mic
        AudioMode.INTERNAL -> R.string.audio_internal
        AudioMode.MIC_AND_INTERNAL -> R.string.audio_both
    },
)

@Composable
fun thermalLabel(status: Int): String = stringResource(
    when (status) {
        1 -> R.string.thermal_light
        2 -> R.string.thermal_moderate
        3 -> R.string.thermal_severe
        4 -> R.string.thermal_critical
        5 -> R.string.thermal_emergency
        6 -> R.string.thermal_fatal
        else -> R.string.thermal_none
    },
)

fun degradationLabel(level: DegradationLevel): String = level.name
