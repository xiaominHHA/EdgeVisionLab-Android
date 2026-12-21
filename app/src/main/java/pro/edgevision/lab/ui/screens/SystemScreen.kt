package pro.edgevision.lab.ui.screens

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import pro.edgevision.lab.BackendMode
import pro.edgevision.lab.ProcessResourceSnapshot
import pro.edgevision.lab.R
import pro.edgevision.lab.ResourceTelemetry
import pro.edgevision.lab.SystemState
import pro.edgevision.lab.ipc.IpcStats
import pro.edgevision.lab.ui.components.*
import pro.edgevision.lab.ui.theme.EdgeVisionThemeTokens
import pro.edgevision.lab.vision.SchedulingStats
import java.util.Locale

@Composable
private fun CadencePanel(state: SystemState, change: (Boolean) -> Unit) {
    ConsolePanel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.cadence_title), modifier = Modifier.weight(1f),
                color = EdgeVisionThemeTokens.colors.textPrimary, style = MaterialTheme.typography.titleSmall)
            Switch(checked = state.adaptive, onCheckedChange = change)
        }
        Text(
            if (state.adaptive) stringResource(R.string.cadence_on, state.lastIntervalMs, state.deferred)
            else stringResource(R.string.cadence_off),
            color = EdgeVisionThemeTokens.colors.textSecondary, style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
fun SystemScreen(
    state: SystemState,
    onSelectBackend: (BackendMode) -> Unit,
    onConnectInference: () -> Unit,
    modifier: Modifier = Modifier,
    onAdaptive: (Boolean) -> Unit = {},
) {
    val colors = EdgeVisionThemeTokens.colors
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvas),
    ) {
        val isWide = maxWidth >= 640.dp
        if (isWide) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    CadencePanel(state, onAdaptive)
                    ProcessAndBackendPanel(
                        state = state,
                        onSelectBackend = onSelectBackend,
                    )
                    BinderIpcPanel(
                        ipc = state.ipc,
                        mode = state.mode,
                        onConnectInference = onConnectInference,
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    ProcessResourcesPanel(
                        mainPid = state.mainPid,
                        resources = state.resources,
                    )
                    SchedulerAndCameraPanel(
                        cameraCallbacks = state.cameraCallbacks,
                        scheduler = state.scheduler,
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                CadencePanel(state, onAdaptive)
                ProcessAndBackendPanel(
                    state = state,
                    onSelectBackend = onSelectBackend,
                )
                ProcessResourcesPanel(
                    mainPid = state.mainPid,
                    resources = state.resources,
                )
                BinderIpcPanel(
                    ipc = state.ipc,
                    mode = state.mode,
                    onConnectInference = onConnectInference,
                )
                SchedulerAndCameraPanel(
                    cameraCallbacks = state.cameraCallbacks,
                    scheduler = state.scheduler,
                )
            }
        }
    }
}

@Composable
private fun ProcessAndBackendPanel(
    state: SystemState,
    onSelectBackend: (BackendMode) -> Unit,
) {
    val colors = EdgeVisionThemeTokens.colors
    ConsolePanel {
        SectionHeader(
            title = stringResource(R.string.system_section_topology),
            trailingBadge = {
                StatusBadge(
                    label = if (state.mode == BackendMode.Remote) {
                        stringResource(R.string.system_badge_isolated)
                    } else {
                        stringResource(R.string.system_badge_in_process)
                    },
                    tone = StatusTone.Accent,
                )
            },
        )
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MetricCell(
                label = stringResource(R.string.system_metric_main_pid),
                value = state.mainPid.toString(),
                caption = stringResource(R.string.system_caption_main_pid),
                tone = StatusTone.Accent,
                modifier = Modifier.weight(1f),
            )
            val workerValue = state.workerPid?.toString() ?: stringResource(R.string.value_unavailable)
            val workerCaption = when {
                state.workerPid != null && state.workerPid == state.mainPid ->
                    stringResource(R.string.system_caption_worker_local)
                state.workerPid != null ->
                    stringResource(R.string.system_caption_worker_remote)
                state.mode == BackendMode.Remote ->
                    stringResource(R.string.system_caption_worker_ipc)
                else ->
                    stringResource(R.string.system_caption_worker_infer)
            }
            MetricCell(
                label = stringResource(R.string.system_metric_worker_pid),
                value = workerValue,
                caption = workerCaption,
                tone = if (state.workerPid != null) StatusTone.Success else StatusTone.Neutral,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.system_backend_mode_label),
            style = MaterialTheme.typography.labelSmall,
            color = colors.textMuted,
        )
        Spacer(Modifier.height(6.dp))
        SegmentedOptionRow(
            options = listOf(
                BackendMode.Local to stringResource(R.string.system_mode_local),
                BackendMode.Remote to stringResource(R.string.system_mode_remote),
            ),
            selected = state.mode,
            onSelect = onSelectBackend,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun BinderIpcPanel(
    ipc: IpcStats,
    mode: BackendMode,
    onConnectInference: () -> Unit,
) {
    val colors = EdgeVisionThemeTokens.colors
    val connectCd = stringResource(R.string.system_btn_connect_cd)
    val (ipcBadgeLabel, ipcBadgeTone) = when {
        !ipc.connected -> stringResource(R.string.system_ipc_disconnected) to
            if (mode == BackendMode.Remote) StatusTone.Danger else StatusTone.Warning
        ipc.sent == 0L -> stringResource(R.string.system_ipc_idle) to StatusTone.Warning
        else -> stringResource(R.string.system_ipc_active) to StatusTone.Success
    }

    ConsolePanel {
        SectionHeader(
            title = stringResource(R.string.system_section_ipc),
            trailingBadge = { StatusBadge(label = ipcBadgeLabel, tone = ipcBadgeTone) },
        )
        Spacer(Modifier.height(10.dp))

        if (!ipc.connected) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(ipcBadgeTone.containerColor())
                    .border(1.dp, ipcBadgeTone.borderColor(), RoundedCornerShape(6.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(R.string.system_ipc_unbound_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = stringResource(R.string.system_ipc_unbound_detail),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    OutlinedButton(
                        onClick = onConnectInference,
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(1.dp, colors.accentBorder),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.accent),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.semantics { contentDescription = connectCd },
                    ) {
                        Icon(
                            imageVector = ConsoleIcons.LinkPlug,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(stringResource(R.string.system_btn_connect), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        } else if (ipc.sent == 0L) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(colors.surfaceRecessed)
                    .border(1.dp, colors.border, RoundedCornerShape(6.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StatusIndicatorDot(tone = StatusTone.Warning, size = 6.dp)
                Text(
                    text = stringResource(R.string.system_ipc_waiting_banner),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
            }
            Spacer(Modifier.height(10.dp))
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MetricCell(
                label = stringResource(R.string.system_metric_sent),
                value = ipc.sent.toString(),
                modifier = Modifier.weight(1f),
            )
            MetricCell(
                label = stringResource(R.string.system_metric_completed),
                value = ipc.completed.toString(),
                tone = if (ipc.completed > 0L) StatusTone.Success else StatusTone.Neutral,
                modifier = Modifier.weight(1f),
            )
            MetricCell(
                label = stringResource(R.string.system_metric_timed_out),
                value = ipc.timedOut.toString(),
                tone = if (ipc.timedOut > 0L) StatusTone.Danger else StatusTone.Neutral,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(6.dp))
        TelemetryRow(
            label = stringResource(R.string.system_row_last_rtt),
            value = formatDurationNs(ipc.lastRoundTripNs),
            tone = if (ipc.lastRoundTripNs != null) StatusTone.Accent else StatusTone.Neutral,
        )
        TelemetryRow(
            label = stringResource(R.string.system_row_replies),
            value = "${ipc.successful} / ${ipc.failed}",
            tone = if (ipc.failed > 0L) StatusTone.Warning else StatusTone.Neutral,
            showDivider = false,
        )
    }
}

@Composable
private fun SchedulerAndCameraPanel(
    cameraCallbacks: Long,
    scheduler: SchedulingStats?,
) {
    ConsolePanel {
        SectionHeader(
            title = stringResource(R.string.system_section_scheduler),
            trailingBadge = {
                if (scheduler == null) {
                    StatusBadge(label = stringResource(R.string.system_badge_unavailable), tone = StatusTone.Warning)
                } else {
                    StatusBadge(label = stringResource(R.string.system_badge_active), tone = StatusTone.Success)
                }
            },
        )
        Spacer(Modifier.height(10.dp))

        TelemetryRow(
            label = stringResource(R.string.system_row_callbacks),
            value = cameraCallbacks.toString(),
            tone = if (cameraCallbacks > 0L) StatusTone.Accent else StatusTone.Neutral,
            showDivider = scheduler != null,
        )

        if (scheduler == null) {
            Spacer(Modifier.height(10.dp))
            StateBanner(
                title = stringResource(R.string.system_scheduler_unavailable_title),
                detail = stringResource(R.string.system_scheduler_unavailable_detail),
                tone = StatusTone.Warning,
                icon = ConsoleIcons.SystemTelemetry,
            )
        } else {
            Spacer(Modifier.height(10.dp))
            SemaphorePermitStrip(scheduler = scheduler)
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MetricCell(
                    label = stringResource(R.string.system_metric_permits),
                    value = scheduler.available.toString(),
                    tone = if (scheduler.available > 0) StatusTone.Success else StatusTone.Warning,
                    modifier = Modifier.weight(1f),
                )
                MetricCell(
                    label = stringResource(R.string.system_metric_in_flight),
                    value = scheduler.inFlight.toString(),
                    tone = if (scheduler.inFlight > 0) StatusTone.Accent else StatusTone.Neutral,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MetricCell(
                    label = stringResource(R.string.system_metric_processed),
                    value = scheduler.processed.toString(),
                    tone = StatusTone.Success,
                    modifier = Modifier.weight(1f),
                )
                MetricCell(
                    label = stringResource(R.string.system_metric_dropped),
                    value = scheduler.dropped.toString(),
                    tone = if (scheduler.dropped > 0L) StatusTone.Warning else StatusTone.Neutral,
                    caption = stringResource(R.string.system_caption_app_rejects),
                    modifier = Modifier.weight(1f),
                )
            }

            val total = scheduler.processed + scheduler.dropped
            if (total > 0L) {
                val dropPct = scheduler.dropped * 100.0 / total
                Spacer(Modifier.height(8.dp))
                TelemetryRow(
                    label = stringResource(R.string.system_row_reject_ratio),
                    value = String.format(Locale.ROOT, "%.1f%%", dropPct),
                    tone = when {
                        dropPct >= 10.0 -> StatusTone.Danger
                        dropPct >= 2.0 -> StatusTone.Warning
                        else -> StatusTone.Success
                    },
                    showDivider = false,
                )
            }
        }
    }
}

@Composable
private fun SemaphorePermitStrip(scheduler: SchedulingStats) {
    val colors = EdgeVisionThemeTokens.colors
    val capacity = (scheduler.available + scheduler.inFlight).coerceAtLeast(1)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.system_semaphore_capacity),
                style = MaterialTheme.typography.labelSmall,
                color = colors.textMuted,
            )
            Text(
                text = stringResource(R.string.system_semaphore_in_use, scheduler.inFlight, capacity),
                style = EdgeVisionThemeTokens.mono.micro,
                color = colors.textSecondary,
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val slots = capacity.coerceAtMost(12)
            val filled = scheduler.inFlight.coerceIn(0, slots)
            for (i in 0 until slots) {
                val inUse = i < filled
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(2.dp))
                        .background(if (inUse) colors.accent else colors.surfaceRecessed)
                        .border(
                            1.dp,
                            if (inUse) colors.accentBorder else colors.border,
                            RoundedCornerShape(2.dp),
                        ),
                )
            }
        }
    }
}

@Composable
private fun ProcessResourcesPanel(
    mainPid: Int,
    resources: ResourceTelemetry,
) {
    val colors = EdgeVisionThemeTokens.colors
    ConsolePanel {
        SectionHeader(
            title = stringResource(R.string.system_section_resources),
            trailingBadge = {
                StatusBadge(label = stringResource(R.string.system_badge_sampling), tone = StatusTone.Accent)
            },
        )
        Spacer(Modifier.height(10.dp))

        ProcessResourceRow(
            title = stringResource(R.string.system_res_main_label, resources.main?.pid ?: mainPid),
            snapshot = resources.main,
        )

        val worker = resources.worker
        if (worker != null) {
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(thickness = 1.dp, color = colors.border)
            Spacer(Modifier.height(10.dp))
            ProcessResourceRow(
                title = stringResource(R.string.system_res_worker_label, worker.pid),
                snapshot = worker,
            )
        } else {
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.system_res_worker_idle),
                style = MaterialTheme.typography.bodySmall,
                color = colors.textMuted,
            )
        }

        if (resources.cpuHistory.size >= 2) {
            Spacer(Modifier.height(12.dp))
            CpuSparkline(
                samples = resources.cpuHistory,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun ProcessResourceRow(
    title: String,
    snapshot: ProcessResourceSnapshot?,
) {
    val colors = EdgeVisionThemeTokens.colors
    val dash = stringResource(R.string.value_unavailable)
    val unitPct = stringResource(R.string.unit_percent)
    val unitMb = stringResource(R.string.unit_mb)

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            style = EdgeVisionThemeTokens.mono.micro,
            color = colors.textSecondary,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MetricCell(
                label = stringResource(R.string.system_res_cpu),
                value = snapshot?.cpuPercent?.let { String.format(Locale.ROOT, "%.1f", it) } ?: dash,
                unit = if (snapshot?.cpuPercent != null) unitPct else null,
                tone = when {
                    snapshot?.cpuPercent == null -> StatusTone.Neutral
                    snapshot.cpuPercent >= 120.0 -> StatusTone.Warning
                    else -> StatusTone.Accent
                },
                modifier = Modifier.weight(1f),
            )
            MetricCell(
                label = stringResource(R.string.system_res_pss),
                value = snapshot?.pssMb?.let { String.format(Locale.ROOT, "%.0f", it) } ?: dash,
                unit = if (snapshot?.pssMb != null) unitMb else null,
                tone = if (snapshot?.pssMb != null) StatusTone.Success else StatusTone.Neutral,
                modifier = Modifier.weight(1f),
            )
            MetricCell(
                label = stringResource(R.string.system_res_threads),
                value = snapshot?.threadCount?.toString() ?: dash,
                tone = StatusTone.Neutral,
                modifier = Modifier.weight(0.85f),
            )
        }
    }
}

@Composable
private fun CpuSparkline(
    samples: List<Float>,
    modifier: Modifier = Modifier,
) {
    val colors = EdgeVisionThemeTokens.colors
    val maxVal = (samples.maxOrNull() ?: 100f).coerceAtLeast(50f)
    val scaleMax = (maxVal * 1.15f).coerceAtLeast(100f)
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.system_res_cpu_trend),
                style = MaterialTheme.typography.labelSmall,
                color = colors.textMuted,
            )
            Text(
                text = String.format(Locale.ROOT, "%.1f%%", samples.last()),
                style = EdgeVisionThemeTokens.mono.micro,
                color = colors.accent,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(colors.surfaceRecessed)
                .border(1.dp, colors.border, RoundedCornerShape(4.dp))
                .padding(horizontal = 6.dp, vertical = 6.dp),
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                drawLine(colors.gridLine, Offset(0f, h * 0.5f), Offset(w, h * 0.5f), 1.dp.toPx())
                if (samples.size < 2) return@Canvas
                val stepX = w / (samples.size - 1).coerceAtLeast(1)
                val path = Path()
                samples.forEachIndexed { idx, value ->
                    val x = idx * stepX
                    val y = h - (value / scaleMax).coerceIn(0f, 1f) * h
                    if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(
                    path = path,
                    color = colors.accent,
                    style = Stroke(width = 1.75.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }
        }
    }
}
