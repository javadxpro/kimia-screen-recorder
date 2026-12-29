package com.kimia.recorder.ui

import android.app.ActivityManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kimia.recorder.R
import com.kimia.recorder.core.encoder.EncoderCandidate
import com.kimia.recorder.core.encoder.EncoderDiscovery
import com.kimia.recorder.core.model.RecorderUiState
import com.kimia.recorder.core.model.VideoCodec
import com.kimia.recorder.nativeengine.NativePerfBridge
import com.kimia.recorder.root.RootDiagnostics
import com.kimia.recorder.root.RootHeuristics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsScreen(
    state: RecorderUiState,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var diagCodecName by rememberSaveable { mutableStateOf(VideoCodec.AVC.name) }
    val diagCodec = runCatching { VideoCodec.valueOf(diagCodecName) }.getOrDefault(VideoCodec.AVC)
    var encoders by remember { mutableStateOf<List<EncoderCandidate>>(emptyList()) }
    var encodersLoaded by remember { mutableStateOf(false) }
    LaunchedEffect(diagCodec) {
        encodersLoaded = false
        encoders = withContext(Dispatchers.Default) { EncoderDiscovery.discover(diagCodec) }
        encodersLoaded = true
    }

    var rootAssessment by remember { mutableStateOf<RootHeuristics.RootAssessment?>(null) }
    var rootProbing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        rootAssessment = withContext(Dispatchers.IO) {
            RootHeuristics.assessHeuristics(
                fileProbe = AndroidRootChecks.fileProbe(),
                packageProbe = AndroidRootChecks.packageProbe(context),
                buildTags = Build.TAGS,
            )
        }
    }

    val deviceRaw = remember(context) { readDeviceRaw(context) }
    val deviceInfo = listOf(
        stringResource(R.string.diag_model) to deviceRaw.model,
        stringResource(R.string.diag_soc) to deviceRaw.soc,
        stringResource(R.string.diag_android_version) to
            "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
        stringResource(R.string.diag_display) to deviceRaw.display,
        stringResource(R.string.diag_cpu_cores) to deviceRaw.cores,
        stringResource(R.string.diag_total_ram) to deviceRaw.ram,
    )
    val hottestZone = RootDiagnostics.hottestZone(NativePerfBridge.thermalZones())
    val nativeInfo: List<Pair<String, String>> = listOf(
        stringResource(R.string.diag_engine_version) to NativePerfBridge.version(),
        stringResource(R.string.diag_clock_ticks) to
            if (NativePerfBridge.isAvailable) NativePerfBridge.clockTicksPerSecond().toString() else "—",
        stringResource(R.string.diag_rss) to
            (NativePerfBridge.rssKb().takeIf { it >= 0 }?.let { Formatters.memoryMb(it / 1024.0) } ?: "—"),
        stringResource(R.string.diag_hottest_zone) to
            (hottestZone?.let { "${it.type} ${"%.1f °C".format(it.tempCelsius)}" }
                ?: stringResource(R.string.game_fps_unavailable)),
    )
    val stats = state.stats

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.diagnostics_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(4.dp))
        }

        // ---- Device --------------------------------------------------------------
        item {
            SectionCard(stringResource(R.string.diag_device)) {
                deviceInfo.forEach { (label, value) -> InfoRow(label, value) }
            }
        }

        // ---- Encoders --------------------------------------------------------------
        item {
            SectionCard(stringResource(R.string.diag_encoder)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = diagCodec == VideoCodec.AVC,
                        onClick = { diagCodecName = VideoCodec.AVC.name },
                        label = { Text(stringResource(R.string.codec_h264)) },
                    )
                    FilterChip(
                        selected = diagCodec == VideoCodec.HEVC,
                        onClick = { diagCodecName = VideoCodec.HEVC.name },
                        label = { Text(stringResource(R.string.codec_h265)) },
                    )
                }
                Spacer(Modifier.height(10.dp))
                if (!encodersLoaded) {
                    Text(stringResource(R.string.diag_loading))
                } else if (encoders.isEmpty()) {
                    Text(
                        text = "—",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    val selectedName = encoders.firstOrNull { it.surfaceInput && it.hardwareAccelerated }?.name
                        ?: encoders.firstOrNull()?.name
                    encoders.forEach { candidate ->
                        EncoderRow(
                            candidate = candidate,
                            selected = candidate.name == selectedName,
                        )
                    }
                }
            }
        }

        // ---- Native engine ------------------------------------------------------------
        item {
            SectionCard(stringResource(R.string.diag_native_engine)) {
                nativeInfo.forEach { (label, value) -> InfoRow(label, value) }
                if (!NativePerfBridge.isAvailable) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.diag_native_fallback),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // ---- Root extension --------------------------------------------------------------
        item {
            val assessment = rootAssessment
            SectionCard(stringResource(R.string.diag_root)) {
                Text(
                    text = when (assessment?.state) {
                        RootHeuristics.RootState.CONFIRMED_ROOT ->
                            stringResource(R.string.root_confirmed)
                        RootHeuristics.RootState.LIKELY_ROOT ->
                            stringResource(R.string.root_likely)
                        RootHeuristics.RootState.NOT_ROOT ->
                            stringResource(R.string.root_not_root)
                        else -> stringResource(R.string.diag_loading)
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                assessment?.indicators?.forEach { indicator ->
                    Text(
                        text = "• $indicator",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.root_status_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    enabled = assessment != null && !rootProbing,
                    onClick = {
                        val base = assessment ?: return@OutlinedButton
                        rootProbing = true
                        scope.launch {
                            val confirmed = withContext(Dispatchers.IO) {
                                RootHeuristics.confirmWithSuProbe(base) {
                                    AndroidRootChecks.runSuIdProbe()
                                }
                            }
                            rootAssessment = confirmed
                            rootProbing = false
                        }
                    },
                ) {
                    Text(stringResource(R.string.diag_run_root_probe))
                }
            }
        }

        // ---- Live performance summary + stats export ------------------------------------------
        item {
            SectionCard(stringResource(R.string.stat_recording_fps)) {
                InfoRow(
                    stringResource(R.string.stat_recording_fps),
                    "${Formatters.fps(stats.recordingFps)} / ${stats.targetFps}",
                )
                InfoRow(stringResource(R.string.diag_pressure), "${stats.pressureScore.toInt()} · ${stats.degradationLevel.name}")
                InfoRow(stringResource(R.string.stat_encoder_latency), Formatters.latencyMs(stats.encoderLatencyMs))
                InfoRow(stringResource(R.string.stat_cpu), Formatters.percent(stats.cpuPercentTotal))
                InfoRow(stringResource(R.string.stat_memory), Formatters.memoryMb(stats.rssMb))
                InfoRow(stringResource(R.string.stat_thermal), thermalLabel(stats.thermalStatus))
                InfoRow(stringResource(R.string.stat_game_fps), stringResource(R.string.game_fps_unavailable))
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = {
                        copyStatsJson(context, state)
                        Toast.makeText(
                            context,
                            context.getString(R.string.diag_stats_copied),
                            Toast.LENGTH_SHORT,
                        ).show()
                    },
                ) {
                    Text(stringResource(R.string.diag_copy_stats))
                }
            }
        }

        // ---- Logs --------------------------------------------------------------------------------
        item {
            SectionCard(stringResource(R.string.diag_logs)) {
                if (state.logs.isEmpty()) {
                    Text(
                        text = stringResource(R.string.diag_no_logs),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    state.logs.forEach { line ->
                        Text(
                            text = line,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Column {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 10.dp),
        )
        Card(
            colors = CardDefaults.cardColors(containerColor = KimiaColors.Surface),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                content()
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            fontFamily = FontFamily.Monospace,
        )
    }
}

@Composable
private fun EncoderRow(candidate: EncoderCandidate, selected: Boolean) {
    val context = LocalContext.current
    val kind = stringResource(
        if (candidate.hardwareAccelerated) R.string.diag_hardware else R.string.diag_software,
    )
    val surface = if (candidate.surfaceInput) {
        " · " + context.getString(R.string.diag_surface_input)
    } else {
        ""
    }
    val maxSize = if (candidate.maxWidth > 0) "${candidate.maxWidth}×${candidate.maxHeight}" else "—"
    val bitrate = if (candidate.bitRateMaxBps > 0) {
        "${candidate.bitRateMinBps / 1_000_000}–${candidate.bitRateMaxBps / 1_000_000} Mbps"
    } else {
        "—"
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = KimiaColors.SurfaceRaised),
        border = if (selected) BorderStroke(1.5.dp, KimiaColors.Accent) else null,
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp),
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = candidate.name,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (selected) {
                    Text(
                        text = stringResource(R.string.diag_selected),
                        style = MaterialTheme.typography.labelSmall,
                        color = KimiaColors.Accent,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            Text(
                text = "$kind$surface · max $maxSize · $bitrate",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private data class DeviceRaw(
    val model: String,
    val soc: String,
    val display: String,
    val cores: String,
    val ram: String,
)

/** Raw (unlocalized) device values; labels are added with stringResource. */
private fun readDeviceRaw(context: Context): DeviceRaw {
    val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
    val display = displayManager.getDisplay(Display.DEFAULT_DISPLAY)
    val size = Point()
    @Suppress("DEPRECATION")
    display?.getRealSize(size)
    // Explicit Double: refreshRate is Float and lub(Float, Double) would
    // otherwise poison every use below.
    val maxRefresh: Double =
        display?.supportedModes?.maxOfOrNull { it.refreshRate.toDouble() } ?: 0.0
    val socModel = if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL else Build.HARDWARE
    val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    val memInfo = ActivityManager.MemoryInfo()
    activityManager.getMemoryInfo(memInfo)
    val ramGb = memInfo.totalMem / 1_073_741_824.0
    val displayText = if (size.x > 0) {
        val refresh = if (maxRefresh > 0) " @ ${String.format(Locale.US, "%.0f", maxRefresh)} Hz" else ""
        "${size.x}×${size.y}$refresh"
    } else {
        "—"
    }
    return DeviceRaw(
        model = "${Build.MANUFACTURER} ${Build.MODEL}",
        soc = socModel,
        display = displayText,
        cores = "${Runtime.getRuntime().availableProcessors()}",
        ram = String.format(Locale.US, "%.1f GB", ramGb),
    )
}

private fun copyStatsJson(context: Context, state: RecorderUiState) {
    val stats = state.stats
    val json = JSONObject().apply {
        put("app", "KIMIA Screen Recorder 1.0.0")
        put("generatedAtEpochMs", System.currentTimeMillis())
        put("phase", state.phase.name)
        put("segmentIndex", state.segmentIndex)
        put("configSummary", state.configSummary ?: "")
        put("encoderName", state.encoderName ?: "")
        put("elapsedSeconds", stats.elapsedUs / 1_000_000.0)
        put("width", stats.width)
        put("height", stats.height)
        put("codec", stats.codecLabel)
        put("recordingFpsMeasured", stats.recordingFps)
        put("targetFps", stats.targetFps)
        put("currentBitrateBps", stats.currentBitrateBps)
        put("targetBitrateBps", stats.targetBitrateBps)
        put("encoderLatencyMsEma", stats.encoderLatencyMs)
        put("recorderCpuPercentTotal", stats.cpuPercentTotal)
        put("recorderRssMb", stats.rssMb)
        put("thermalStatusAndroid", stats.thermalStatus)
        put("pressureScore", stats.pressureScore)
        put("degradationLevel", stats.degradationLevel.name)
        put("droppedFramesEstimate", stats.droppedFramesEstimate)
        put("bytesWritten", stats.bytesWritten)
        put("freeStorageMb", stats.freeStorageMb)
        put("audioStatus", stats.audioStatus)
        put("gameFps", "unavailable - not measured by this app")
        put("logs", state.logs.joinToString("\n"))
    }
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("kimia-stats", json.toString(2)))
}
