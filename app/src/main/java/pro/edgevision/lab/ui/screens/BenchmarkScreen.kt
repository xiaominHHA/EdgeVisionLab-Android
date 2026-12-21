package pro.edgevision.lab.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import pro.edgevision.lab.BackendMode
import pro.edgevision.lab.BenchmarkRunRecord
import pro.edgevision.lab.BenchmarkState
import pro.edgevision.lab.R
import pro.edgevision.lab.benchmark.BenchmarkScenario
import pro.edgevision.lab.benchmark.BenchmarkSummary
import pro.edgevision.lab.ui.components.*
import pro.edgevision.lab.ui.theme.EdgeVisionThemeTokens
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun BenchmarkScreen(
    state: BenchmarkState,
    backendMode: BackendMode,
    onSelectBackend: (BackendMode) -> Unit,
    onSelectScenario: (BenchmarkScenario) -> Unit,
    onSelectDuration: (Int) -> Unit,
    onStartRun: () -> Unit,
    onStopRun: () -> Unit,
    onExportRun: (BenchmarkRunRecord) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EdgeVisionThemeTokens.colors
    val summary = state.summary

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvas)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        BenchmarkExperimentConsole(
            state = state,
            backendMode = backendMode,
            onSelectBackend = onSelectBackend,
            onSelectScenario = onSelectScenario,
            onSelectDuration = onSelectDuration,
            onStartRun = onStartRun,
            onStopRun = onStopRun,
        )

        if (summary == null || summary.samples <= 0) {
            BenchmarkEmptyState(backendMode = backendMode)
        } else {
            BenchmarkActiveDashboard(
                summary = summary,
                backendMode = backendMode,
            )
        }

        BenchmarkHistoryPanel(
            runs = state.recentRuns,
            onExportRun = onExportRun,
        )
    }
}

@Composable
private fun BenchmarkExperimentConsole(
    state: BenchmarkState,
    backendMode: BackendMode,
    onSelectBackend: (BackendMode) -> Unit,
    onSelectScenario: (BenchmarkScenario) -> Unit,
    onSelectDuration: (Int) -> Unit,
    onStartRun: () -> Unit,
    onStopRun: () -> Unit,
) {
    val colors = EdgeVisionThemeTokens.colors
    ConsolePanel {
        SectionHeader(
            title = stringResource(R.string.bench_section_controls),
            trailingBadge = {
                if (state.recording) {
                    StatusBadge(
                        label = stringResource(R.string.bench_badge_recording, state.remainingSec),
                        tone = StatusTone.Danger,
                    )
                } else {
                    StatusBadge(
                        label = stringResource(R.string.bench_badge_ready),
                        tone = StatusTone.Success,
                    )
                }
            },
        )
        Spacer(Modifier.height(10.dp))

        Text(
            text = stringResource(R.string.bench_label_scenario),
            style = MaterialTheme.typography.labelSmall,
            color = colors.textMuted,
        )
        Spacer(Modifier.height(6.dp))
        SegmentedOptionRow(
            options = listOf(
                BenchmarkScenario.LIVE_FACE to stringResource(R.string.bench_scenario_live),
                BenchmarkScenario.PHOTO_REPLAY to stringResource(R.string.bench_scenario_photo),
            ),
            selected = state.scenario,
            onSelect = { if (!state.recording) onSelectScenario(it) },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(6.dp))
        SegmentedOptionRow(
            options = listOf(
                BenchmarkScenario.VIDEO_REPLAY to stringResource(R.string.bench_scenario_video),
                BenchmarkScenario.MULTI_FACE to stringResource(R.string.bench_scenario_multi),
            ),
            selected = state.scenario,
            onSelect = { if (!state.recording) onSelectScenario(it) },
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.bench_label_backend),
            style = MaterialTheme.typography.labelSmall,
            color = colors.textMuted,
        )
        Spacer(Modifier.height(6.dp))
        SegmentedOptionRow(
            options = listOf(
                BackendMode.Local to stringResource(R.string.system_mode_local),
                BackendMode.Remote to stringResource(R.string.system_mode_remote),
            ),
            selected = backendMode,
            onSelect = { if (!state.recording) onSelectBackend(it) },
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.bench_label_duration),
            style = MaterialTheme.typography.labelSmall,
            color = colors.textMuted,
        )
        Spacer(Modifier.height(6.dp))
        SegmentedOptionRow(
            options = listOf(15 to "15s", 30 to "30s", 60 to "60s"),
            selected = state.durationSec,
            onSelect = { if (!state.recording) onSelectDuration(it) },
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(12.dp))
        if (state.recording) {
            Button(
                onClick = onStopRun,
                shape = RoundedCornerShape(6.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.danger,
                    contentColor = Color(0xFF1F0505),
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.bench_btn_stop_run, state.remainingSec),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        } else {
            Button(
                onClick = onStartRun,
                shape = RoundedCornerShape(6.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.accent,
                    contentColor = Color(0xFF04131D),
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.bench_btn_start_run, state.durationSec),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
private fun BenchmarkEmptyState(backendMode: BackendMode) {
    val dash = stringResource(R.string.value_unavailable)
    val unitMs = stringResource(R.string.unit_ms)
    ConsolePanel {
        SectionHeader(
            title = stringResource(R.string.bench_section_empty),
            trailingBadge = {
                StatusBadge(label = stringResource(R.string.bench_badge_no_samples), tone = StatusTone.Neutral)
            },
        )
        Spacer(Modifier.height(12.dp))
        StateBanner(
            title = stringResource(R.string.bench_empty_title),
            detail = stringResource(R.string.bench_empty_detail, backendMode.name),
            tone = StatusTone.Neutral,
            icon = ConsoleIcons.BenchmarkGauge,
        )
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MetricCell(label = stringResource(R.string.bench_metric_samples), value = "0", modifier = Modifier.weight(1f))
            MetricCell(label = stringResource(R.string.bench_metric_p50), value = dash, unit = unitMs, modifier = Modifier.weight(1f))
            MetricCell(label = stringResource(R.string.bench_metric_p95), value = dash, unit = unitMs, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun BenchmarkActiveDashboard(
    summary: BenchmarkSummary,
    backendMode: BackendMode,
) {
    val colors = EdgeVisionThemeTokens.colors
    val dash = stringResource(R.string.value_unavailable)
    val unitMs = stringResource(R.string.unit_ms)
    val unitFps = stringResource(R.string.unit_fps)
    val unitFrames = stringResource(R.string.unit_frames)
    val unitPct = stringResource(R.string.unit_percent)

    val animFps by animateFloatAsState(
        targetValue = (summary.fps ?: 0.0).toFloat(),
        animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
        label = "fps",
    )
    val animP50Ms by animateFloatAsState(
        targetValue = (summary.p50Ns ?: 0L) / 1_000_000f,
        animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
        label = "p50",
    )
    val animP95Ms by animateFloatAsState(
        targetValue = (summary.p95Ns ?: 0L) / 1_000_000f,
        animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
        label = "p95",
    )
    val animIpcP95Ms by animateFloatAsState(
        targetValue = (summary.ipcP95Ns ?: 0L) / 1_000_000f,
        animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
        label = "ipcP95",
    )
    val animDropRate by animateFloatAsState(
        targetValue = (summary.dropRate ?: 0.0).toFloat().coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
        label = "dropRate",
    )

    ConsolePanel {
        SectionHeader(
            title = stringResource(R.string.bench_section_summary),
            trailingBadge = {
                StatusBadge(
                    label = stringResource(
                        R.string.bench_badge_samples,
                        summary.samples,
                        backendMode.name.uppercase(Locale.ROOT),
                    ),
                    tone = StatusTone.Accent,
                )
            },
        )
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MetricCell(
                label = stringResource(R.string.bench_metric_fps),
                value = if (summary.fps != null) String.format(Locale.ROOT, "%.1f", animFps) else dash,
                unit = if (summary.fps != null) unitFps else null,
                tone = StatusTone.Success,
                modifier = Modifier.weight(1f),
            )
            MetricCell(
                label = stringResource(R.string.bench_metric_samples),
                value = summary.samples.toString(),
                unit = unitFrames,
                tone = StatusTone.Accent,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MetricCell(
                label = stringResource(R.string.bench_metric_p50),
                value = if (summary.p50Ns != null) String.format(Locale.ROOT, "%.1f", animP50Ms) else dash,
                unit = if (summary.p50Ns != null) unitMs else null,
                tone = StatusTone.Accent,
                modifier = Modifier.weight(1f),
            )
            MetricCell(
                label = stringResource(R.string.bench_metric_p95),
                value = if (summary.p95Ns != null) String.format(Locale.ROOT, "%.1f", animP95Ms) else dash,
                unit = if (summary.p95Ns != null) unitMs else null,
                tone = StatusTone.Warning,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val dropRate = summary.dropRate
            val dropTone = when {
                dropRate == null -> StatusTone.Neutral
                dropRate >= 0.10 -> StatusTone.Danger
                dropRate >= 0.02 -> StatusTone.Warning
                else -> StatusTone.Success
            }
            MetricCell(
                label = stringResource(R.string.bench_metric_drop_rate),
                value = if (dropRate != null) String.format(Locale.ROOT, "%.1f", animDropRate * 100f) else dash,
                unit = if (dropRate != null) unitPct else null,
                caption = stringResource(R.string.bench_caption_app_drops),
                tone = dropTone,
                modifier = Modifier.weight(1f),
            )
            MetricCell(
                label = stringResource(R.string.bench_metric_ipc_p95),
                value = if (summary.ipcP95Ns != null) String.format(Locale.ROOT, "%.1f", animIpcP95Ms) else dash,
                unit = if (summary.ipcP95Ns != null) unitMs else null,
                caption = if (summary.ipcP95Ns == null) {
                    stringResource(R.string.bench_caption_remote_only)
                } else {
                    stringResource(R.string.bench_caption_binder_p95)
                },
                tone = if (summary.ipcP95Ns != null) StatusTone.Accent else StatusTone.Neutral,
                modifier = Modifier.weight(1f),
            )
        }
    }

    val p50Label = stringResource(R.string.bench_bar_e2e_p50)
    val p95Label = stringResource(R.string.bench_bar_e2e_p95)
    val ipcP95Label = stringResource(R.string.bench_bar_ipc_p95)
    val bars = buildList {
        if (summary.p50Ns != null) add(LatencyBarItem(p50Label, animP50Ms, colors.accent))
        if (summary.p95Ns != null) add(LatencyBarItem(p95Label, animP95Ms, colors.warning))
        if (summary.ipcP95Ns != null) add(LatencyBarItem(ipcP95Label, animIpcP95Ms, colors.success))
    }
    if (bars.isNotEmpty()) {
        ConsolePanel {
            SectionHeader(
                title = stringResource(R.string.bench_section_latency),
                trailingText = stringResource(R.string.bench_unit_milliseconds),
            )
            Spacer(Modifier.height(12.dp))
            LatencyBarChart(
                bars = bars,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    val measuredDropRate = summary.dropRate
    if (measuredDropRate != null) {
        val dropTone = when {
            measuredDropRate >= 0.10 -> StatusTone.Danger
            measuredDropRate >= 0.02 -> StatusTone.Warning
            else -> StatusTone.Success
        }
        val pctFormatted = String.format(Locale.ROOT, "%.1f%%", animDropRate * 100f)
        ConsolePanel {
            SectionHeader(
                title = stringResource(R.string.bench_section_integrity),
                trailingText = stringResource(R.string.bench_dropped_pct, pctFormatted),
            )
            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(colors.surfaceRecessed)
                    .border(1.dp, colors.border, RoundedCornerShape(4.dp)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(animDropRate.coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .background(dropTone.foregroundColor()),
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("0%", style = EdgeVisionThemeTokens.mono.micro, color = colors.textMuted)
                Text("50%", style = EdgeVisionThemeTokens.mono.micro, color = colors.textMuted)
                Text("100%", style = EdgeVisionThemeTokens.mono.micro, color = colors.textMuted)
            }
        }
    }
}

private data class LatencyBarItem(
    val label: String,
    val valueMs: Float,
    val color: Color,
)

@Composable
private fun LatencyBarChart(
    bars: List<LatencyBarItem>,
    modifier: Modifier = Modifier,
) {
    val colors = EdgeVisionThemeTokens.colors
    val maxVal = (bars.maxOfOrNull { it.valueMs } ?: 1f).coerceAtLeast(1f)
    val scaleMax = (maxVal * 1.15f).coerceAtLeast(10f)

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        for (bar in bars) {
            val fraction = (bar.valueMs / scaleMax).coerceIn(0f, 1f)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = bar.label,
                        style = EdgeVisionThemeTokens.mono.micro,
                        color = colors.textSecondary,
                    )
                    Text(
                        text = String.format(Locale.ROOT, "%.1f ms", bar.valueMs),
                        style = EdgeVisionThemeTokens.mono.metricSmall,
                        color = colors.textPrimary,
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(14.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(colors.surfaceRecessed)
                        .border(1.dp, colors.border, RoundedCornerShape(3.dp)),
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        for (q in 1..3) {
                            val x = size.width * (q / 4f)
                            drawLine(
                                color = colors.gridLine,
                                start = Offset(x, 0f),
                                end = Offset(x, size.height),
                                strokeWidth = 1.dp.toPx(),
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fraction)
                            .fillMaxHeight()
                            .background(bar.color.copy(alpha = 0.85f)),
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("0 ms", style = EdgeVisionThemeTokens.mono.micro, color = colors.textMuted)
            Text(
                String.format(Locale.ROOT, "%.0f ms", scaleMax / 2f),
                style = EdgeVisionThemeTokens.mono.micro,
                color = colors.textMuted,
            )
            Text(
                String.format(Locale.ROOT, "%.0f ms", scaleMax),
                style = EdgeVisionThemeTokens.mono.micro,
                color = colors.textMuted,
            )
        }
    }
}

@Composable
private fun BenchmarkHistoryPanel(
    runs: List<BenchmarkRunRecord>,
    onExportRun: (BenchmarkRunRecord) -> Unit,
) {
    val colors = EdgeVisionThemeTokens.colors
    val formatter = SimpleDateFormat("MM-dd HH:mm:ss", Locale.ROOT)
    ConsolePanel {
        SectionHeader(
            title = stringResource(R.string.bench_section_history),
            trailingText = stringResource(R.string.bench_history_count, runs.size),
        )
        Spacer(Modifier.height(10.dp))
        if (runs.isEmpty()) {
            Text(
                text = stringResource(R.string.bench_history_empty),
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
            )
        } else {
            runs.take(8).forEachIndexed { idx, record ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(
                        modifier = Modifier.weight(1f).padding(end = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            StatusBadge(
                                label = record.modeLabel,
                                tone = if (record.modeLabel == "REMOTE") StatusTone.Success else StatusTone.Accent,
                                showDot = false,
                            )
                            Text(
                                text = formatter.format(Date(record.lastModifiedMs)),
                                style = EdgeVisionThemeTokens.mono.micro,
                                color = colors.textSecondary,
                                maxLines = 1,
                            )
                        }
                        val kb = String.format(Locale.ROOT, "%.1f KB", record.sizeBytes / 1024.0)
                        Text(
                            text = "${record.fileName.take(18)}… · $kb",
                            style = EdgeVisionThemeTokens.mono.micro,
                            color = colors.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    OutlinedButton(
                        onClick = { onExportRun(record) },
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(1.dp, colors.accentBorder),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.accent),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Text(stringResource(R.string.bench_btn_export), style = MaterialTheme.typography.labelMedium)
                    }
                }
                if (idx < runs.take(8).lastIndex) {
                    HorizontalDivider(thickness = 1.dp, color = colors.border.copy(alpha = 0.65f))
                }
            }
        }
    }
}
