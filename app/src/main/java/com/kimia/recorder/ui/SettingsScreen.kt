package com.kimia.recorder.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import com.kimia.recorder.ui.components.GlassCard
import com.kimia.recorder.ui.components.KimiaSectionTitle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kimia.recorder.R
import com.kimia.recorder.core.model.AudioMode
import com.kimia.recorder.core.audio.AudioCaptureFactory
import com.kimia.recorder.core.model.RecordingProfile
import com.kimia.recorder.core.model.ResolutionPreset
import com.kimia.recorder.core.model.VideoCodec
import com.kimia.recorder.core.settings.RecorderSettings
import com.kimia.recorder.core.settings.RecorderSettingsData
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: RecorderSettingsData,
    overlayGranted: Boolean,
    onProfileSelected: (RecordingProfile) -> Unit,
    onManualChange: ((RecorderSettingsData) -> RecorderSettingsData) -> Unit,
    onSettingsChange: ((RecorderSettingsData) -> RecorderSettingsData) -> Unit,
    onRequestOverlayPermission: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
    ) {
        item {
            Spacer(Modifier.height(20.dp))
            Text(
                text = stringResource(R.string.settings_title),
                style = MaterialTheme.typography.headlineSmall.copy(brush = KimiaSignatureBrush),
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.settings_fps_cap_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(18.dp))
        }

        // ---- Profile preset -------------------------------------------------
        item {
            SectionTitle(stringResource(R.string.settings_profile))
            Card(
                colors = CardDefaults.cardColors(containerColor = KimiaColors.Surface),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(vertical = 6.dp)) {
                    RecordingProfile.PRESETS.forEach { profile ->
                        val selected = settings.profileId == profile.id
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onProfileSelected(profile) }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = selected, onClick = { onProfileSelected(profile) })
                            Column(modifier = Modifier.padding(start = 10.dp)) {
                                Text(
                                    text = stringResource(profileNameRes(profile.id)),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = stringResource(profileDescRes(profile.id)),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    if (settings.profileId == "custom") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = true, onClick = null)
                            Column(modifier = Modifier.padding(start = 10.dp)) {
                                Text(
                                    text = stringResource(R.string.profile_custom),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "${settings.fps}fps · ${Formatters.mbps(settings.bitrateBps)} Mbps",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }

        // ---- Resolution -------------------------------------------------------
        item {
            SectionTitle(stringResource(R.string.settings_resolution))
            FlowRow(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                ResolutionPreset.values().forEach { preset ->
                    FilterChip(
                        selected = settings.resolutionPreset == preset,
                        onClick = { onManualChange { it.copy(resolutionPreset = preset) } },
                        label = {
                            Text(
                                stringResource(
                                    when (preset) {
                                        ResolutionPreset.DEVICE -> R.string.resolution_device
                                        ResolutionPreset.P1080 -> R.string.resolution_1080p
                                        ResolutionPreset.P720 -> R.string.resolution_720p
                                        ResolutionPreset.P480 -> R.string.resolution_480p
                                    },
                                ),
                            )
                        },
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
        }

        // ---- FPS ---------------------------------------------------------------
        item {
            SectionTitle(stringResource(R.string.settings_fps))
            FlowRow(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                RecorderSettings.FPS_OPTIONS.forEach { fps ->
                    FilterChip(
                        selected = settings.fps == fps,
                        onClick = { onManualChange { it.copy(fps = fps) } },
                        label = { Text("$fps") },
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
        }

        // ---- Bitrate -------------------------------------------------------------
        item {
            SectionTitle(stringResource(R.string.settings_bitrate))
            val bitrateMbps = settings.bitrateBps / 1_000_000f
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = String.format(Locale.US, "%.0f Mbps", bitrateMbps),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                val audioBps = if (settings.audioMode == AudioMode.OFF) 0
                else AudioCaptureFactory.AAC_BITRATE_BPS
                val bytesPerMin = (settings.bitrateBps + audioBps) * 60L / 8L
                Text(
                    text = stringResource(
                        R.string.settings_est_size,
                        Formatters.fileMb(bytesPerMin),
                        Formatters.fileMb(bytesPerMin * 10),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            var lastBitrateStep by remember { mutableIntStateOf(-1) }
            Slider(
                value = bitrateMbps,
                onValueChange = { value ->
                    val step = value.toInt()
                    if (step != lastBitrateStep) {
                        lastBitrateStep = step
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    onManualChange {
                        it.copy(bitrateBps = (value.toInt() * 1_000_000).coerceIn(
                            RecorderSettings.MIN_BITRATE_BPS,
                            RecorderSettings.MAX_BITRATE_BPS,
                        ))
                    }
                },
                valueRange = 1f..40f,
                steps = 38,
            )
            Spacer(Modifier.height(18.dp))
        }

        // ---- Codec -----------------------------------------------------------------
        item {
            SectionTitle(stringResource(R.string.settings_codec))
            FlowRow(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = settings.codec == VideoCodec.AVC,
                    onClick = { onManualChange { it.copy(codec = VideoCodec.AVC) } },
                    label = { Text(stringResource(R.string.codec_h264)) },
                )
                FilterChip(
                    selected = settings.codec == VideoCodec.HEVC,
                    onClick = { onManualChange { it.copy(codec = VideoCodec.HEVC) } },
                    label = { Text(stringResource(R.string.codec_h265)) },
                )
            }
            if (settings.codec == VideoCodec.HEVC) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.codec_h265_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(18.dp))
        }

        // ---- Audio -------------------------------------------------------------------
        item {
            SectionTitle(stringResource(R.string.settings_audio))
            FlowRow(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                AudioMode.values().forEach { mode ->
                    FilterChip(
                        selected = settings.audioMode == mode,
                        onClick = { onManualChange { it.copy(audioMode = mode) } },
                        label = { Text(audioModeLabel(mode)) },
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
        }

        // ---- Countdown + auto-stop ---------------------------------------------------
        item {
            SectionTitle(stringResource(R.string.settings_countdown))
            FlowRow(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                listOf(0, 3, 5).forEach { seconds ->
                    FilterChip(
                        selected = settings.countdownSeconds == seconds,
                        onClick = { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); onSettingsChange { it.copy(countdownSeconds = seconds) } },
                        label = {
                            Text(
                                if (seconds == 0) stringResource(R.string.setting_off)
                                else stringResource(R.string.setting_seconds, seconds)
                            )
                        },
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            SectionTitle(stringResource(R.string.settings_autostop))
            FlowRow(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                listOf(0, 5, 10, 20, 30, 60).forEach { minutes ->
                    FilterChip(
                        selected = settings.autoStopMinutes == minutes,
                        onClick = { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); onSettingsChange { it.copy(autoStopMinutes = minutes) } },
                        label = {
                            Text(
                                if (minutes == 0) stringResource(R.string.setting_off)
                                else stringResource(R.string.setting_minutes, minutes)
                            )
                        },
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
        }

        // ---- Performance First + floating controls -----------------------------------
        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    SwitchRow(
                        title = stringResource(R.string.settings_performance_first),
                        description = stringResource(R.string.settings_performance_first_desc),
                        checked = settings.adaptiveEnabled,
                        onCheckedChange = { checked ->
                            onSettingsChange { it.copy(adaptiveEnabled = checked) }
                        },
                    )
                    SwitchRow(
                        title = stringResource(R.string.settings_floating),
                        description = stringResource(R.string.settings_floating_desc),
                        checked = settings.floatingControls,
                        onCheckedChange = { checked ->
                            onSettingsChange { it.copy(floatingControls = checked) }
                        },
                    )
                    SwitchRow(
                        title = stringResource(R.string.settings_keep_screen_on),
                        description = stringResource(R.string.settings_keep_screen_on_desc),
                        checked = settings.keepScreenOn,
                        onCheckedChange = { checked ->
                            onSettingsChange { it.copy(keepScreenOn = checked) }
                        },
                    )
                    if (settings.floatingControls && !overlayGranted) {
                        OutlinedButton(
                            onClick = onRequestOverlayPermission,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        ) {
                            Text(stringResource(R.string.settings_overlay_permission))
                        }
                    }
                }
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    KimiaSectionTitle(text = text)
}

@Composable
private fun SwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = { value ->
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onCheckedChange(value)
            },
        )
    }
}

fun profileDescRes(profileId: String): Int = when (profileId) {
    "performance" -> R.string.profile_performance_desc
    "balanced" -> R.string.profile_balanced_desc
    "gaming" -> R.string.profile_gaming_desc
    "quality" -> R.string.profile_quality_desc
    else -> R.string.profile_custom
}
