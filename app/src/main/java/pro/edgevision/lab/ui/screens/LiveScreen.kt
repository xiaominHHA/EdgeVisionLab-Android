package pro.edgevision.lab.ui.screens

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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import pro.edgevision.lab.BackendMode
import pro.edgevision.lab.CameraStatus
import pro.edgevision.lab.LiveState
import pro.edgevision.lab.R
import pro.edgevision.lab.benchmark.FrameSample
import pro.edgevision.lab.inference.InferenceStatus
import pro.edgevision.lab.inference.PadState
import pro.edgevision.lab.inference.CaptureIssue
import pro.edgevision.lab.ui.components.*
import pro.edgevision.lab.ui.theme.EdgeVisionThemeTokens
import java.util.Locale

private val IpcOverheadTint = Color(0xFF818CF8)

@Composable
fun LiveScreen(
    state: LiveState,
    backendMode: BackendMode,
    ipcConnected: Boolean,
    hasCameraPermission: Boolean,
    onRequestCameraPermission: () -> Unit,
    onRetryPreview: () -> Unit,
    cameraPreview: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
    benchmarkRecording: Boolean = false,
    benchmarkRemainingSec: Int = 0,
    benchmarkScenarioLabel: String = "",
    onStopBenchmarkRun: () -> Unit = {},
) {
    val colors = EdgeVisionThemeTokens.colors
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvas),
    ) {
        val isLandscape = maxWidth > maxHeight && maxWidth >= 560.dp
        if (isLandscape) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                LiveViewport(
                    state = state,
                    hasCameraPermission = hasCameraPermission,
                    onRequestCameraPermission = onRequestCameraPermission,
                    onRetryPreview = onRetryPreview,
                    cameraPreview = cameraPreview,
                    benchmarkRecording = benchmarkRecording,
                    benchmarkRemainingSec = benchmarkRemainingSec,
                    benchmarkScenarioLabel = benchmarkScenarioLabel,
                    onStopBenchmarkRun = onStopBenchmarkRun,
                    modifier = Modifier
                        .weight(1.3f)
                        .fillMaxHeight(),
                )
                LiveTelemetryDock(
                    state = state,
                    backendMode = backendMode,
                    ipcConnected = ipcConnected,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                LiveViewport(
                    state = state,
                    hasCameraPermission = hasCameraPermission,
                    onRequestCameraPermission = onRequestCameraPermission,
                    onRetryPreview = onRetryPreview,
                    cameraPreview = cameraPreview,
                    benchmarkRecording = benchmarkRecording,
                    benchmarkRemainingSec = benchmarkRemainingSec,
                    benchmarkScenarioLabel = benchmarkScenarioLabel,
                    onStopBenchmarkRun = onStopBenchmarkRun,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                )
                LiveTelemetryDock(
                    state = state,
                    backendMode = backendMode,
                    ipcConnected = ipcConnected,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun LiveViewport(
    state: LiveState,
    hasCameraPermission: Boolean,
    onRequestCameraPermission: () -> Unit,
    onRetryPreview: () -> Unit,
    cameraPreview: @Composable (Modifier) -> Unit,
    benchmarkRecording: Boolean,
    benchmarkRemainingSec: Int,
    benchmarkScenarioLabel: String,
    onStopBenchmarkRun: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EdgeVisionThemeTokens.colors
    val viewportShape = MaterialTheme.shapes.large
    Box(
        modifier = modifier
            .clip(viewportShape)
            .background(colors.surfaceRecessed)
            .border(1.dp, colors.border, viewportShape),
    ) {
        if (!hasCameraPermission) {
            PermissionRequiredSurface(
                onRequestCameraPermission = onRequestCameraPermission,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            cameraPreview(Modifier.fillMaxSize())

            ViewfinderFrameOverlay(
                color = colors.accent.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxSize(),
            )

            // Top translucent status strip
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(colors.surfaceOverlay)
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f, fill = false),
                ) {
                    val (camLabel, camTone) = state.camera.badgeInfo()
                    StatusBadge(label = camLabel, tone = camTone)
                    val (modelLabel, modelTone) = state.model.modelBadgeInfo()
                    StatusBadge(label = modelLabel, tone = modelTone)
                }
                Spacer(Modifier.width(6.dp))
                val (detLabel, detTone) = state.detectionBadgeInfo()
                StatusBadge(label = detLabel, tone = detTone, showDot = false)
            }

            val guidance = when (state.issue) {
                CaptureIssue.DARK -> R.string.quality_dark
                CaptureIssue.BRIGHT -> R.string.quality_bright
                CaptureIssue.BLUR -> R.string.quality_blur
                CaptureIssue.EYE_GLARE -> R.string.quality_glare
                null -> null
            }
            if (state.pose == null && guidance != null && !benchmarkRecording) {
                Text(stringResource(guidance), color = colors.textPrimary,
                    modifier = Modifier.align(Alignment.BottomCenter)
                        .background(colors.surfaceOverlay).padding(10.dp))
            }
            state.pose?.let { step ->
                val prompt = when {
                    guidance != null -> guidance
                    state.padState != PadState.CONFIRMED -> R.string.pose_wait
                    step.poses == 0 -> R.string.pose_front
                    step.poses == 1 -> R.string.pose_side
                    else -> R.string.pose_other
                }
                Column(
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .background(colors.surfaceOverlay).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("${step.poses + 1} / 3   " + stringResource(prompt),
                        style = MaterialTheme.typography.titleSmall, color = colors.textPrimary)
                    LinearProgressIndicator(
                        progress = { (step.poses * 3 + step.samples) / 9f },
                        modifier = Modifier.fillMaxWidth(), color = colors.accent,
                    )
                }
            }

            if (benchmarkRecording) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(colors.dangerMuted)
                        .border(1.dp, colors.danger.copy(alpha = 0.55f))
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        StatusIndicatorDot(tone = StatusTone.Danger, size = 7.dp)
                        Text(
                            text = stringResource(
                                R.string.live_rec_banner,
                                benchmarkRemainingSec / 60,
                                benchmarkRemainingSec % 60,
                                benchmarkScenarioLabel,
                            ),
                            style = EdgeVisionThemeTokens.mono.metricSmall,
                            color = colors.danger,
                            maxLines = 1,
                        )
                    }
                    TextButton(
                        onClick = onStopBenchmarkRun,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.live_rec_stop),
                            style = EdgeVisionThemeTokens.mono.micro,
                            color = colors.textPrimary,
                        )
                    }
                }
            }

            if (state.camera != CameraStatus.Failed && state.model != InferenceStatus.READY) {
                val (noticeText, noticeTone) = when (state.model) {
                    InferenceStatus.MODEL_UNAVAILABLE ->
                        stringResource(R.string.live_notice_model_unavailable) to StatusTone.Warning
                    InferenceStatus.FAILED ->
                        stringResource(R.string.live_notice_failed) to StatusTone.Danger
                    InferenceStatus.TIMEOUT ->
                        stringResource(R.string.live_notice_timeout) to StatusTone.Warning
                    InferenceStatus.DISCONNECTED ->
                        stringResource(R.string.live_notice_disconnected) to StatusTone.Danger
                    InferenceStatus.READY -> "" to StatusTone.Success
                }
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(colors.surfaceOverlay)
                        .border(1.dp, noticeTone.borderColor())
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StatusIndicatorDot(tone = noticeTone, size = 6.dp)
                    Text(
                        text = noticeText,
                        style = MaterialTheme.typography.bodySmall,
                        color = noticeTone.foregroundColor(),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (state.camera == CameraStatus.Failed) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(colors.surfaceOverlay)
                        .padding(20.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    StateBanner(
                        title = stringResource(R.string.live_camera_failed_title),
                        detail = stringResource(R.string.live_camera_failed_detail),
                        tone = StatusTone.Danger,
                        icon = ConsoleIcons.WarningTriangle,
                        actionLabel = stringResource(R.string.live_retry_preview),
                        onAction = onRetryPreview,
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionRequiredSurface(
    onRequestCameraPermission: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EdgeVisionThemeTokens.colors
    val allowCameraCd = stringResource(R.string.live_allow_camera_cd)
    Box(
        modifier = modifier
            .background(colors.surfaceRecessed)
            .padding(20.dp),
        contentAlignment = Alignment.Center,
    ) {
        ViewfinderFrameOverlay(
            color = colors.borderStrong.copy(alpha = 0.6f),
            modifier = Modifier.fillMaxSize(),
        )
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.widthIn(max = 300.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.accentMuted)
                    .border(1.dp, colors.accentBorder, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = ConsoleIcons.CameraLens,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(24.dp),
                )
            }
            Text(
                text = stringResource(R.string.live_permission_title),
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary,
            )
            Text(
                text = stringResource(R.string.live_permission_detail),
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
            )
            Button(
                onClick = onRequestCameraPermission,
                shape = RoundedCornerShape(6.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.accent,
                    contentColor = Color(0xFF04131D),
                ),
                modifier = Modifier.semantics { contentDescription = allowCameraCd },
            ) {
                Text(stringResource(R.string.live_allow_camera), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun ViewfinderFrameOverlay(
    color: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val inset = 14.dp.toPx()
        val arm = 18.dp.toPx()
        val stroke = 1.5.dp.toPx()
        val w = size.width
        val h = size.height
        if (w < inset * 3 || h < inset * 3) return@Canvas

        drawLine(color, Offset(inset, inset), Offset(inset + arm, inset), stroke)
        drawLine(color, Offset(inset, inset), Offset(inset, inset + arm), stroke)
        drawLine(color, Offset(w - inset, inset), Offset(w - inset - arm, inset), stroke)
        drawLine(color, Offset(w - inset, inset), Offset(w - inset, inset + arm), stroke)
        drawLine(color, Offset(inset, h - inset), Offset(inset + arm, h - inset), stroke)
        drawLine(color, Offset(inset, h - inset), Offset(inset, h - inset - arm), stroke)
        drawLine(color, Offset(w - inset, h - inset), Offset(w - inset - arm, h - inset), stroke)
        drawLine(color, Offset(w - inset, h - inset), Offset(w - inset, h - inset - arm), stroke)
    }
}

private data class StageBreakdown(
    val totalNs: Long,
    val scrfdNs: Long,
    val padNs: Long,
    val faceNs: Long,
    val ipcRttNs: Long?,
    val ipcOverheadNs: Long,
    val otherNs: Long,
)

private fun FrameSample.stageBreakdown(): StageBreakdown {
    val total = (finishedAtNs - startedAtNs).coerceAtLeast(0L)
    val scrfd = (detectionLatencyNs ?: 0L).coerceAtLeast(0L)
    val pad = (padLatencyNs ?: 0L).coerceAtLeast(0L)
    val face = (recognitionLatencyNs ?: 0L).coerceAtLeast(0L)
    val ipcRtt = ipcRoundTripNs?.coerceAtLeast(0L)
    val remoteCompute = pad + face
    // Remote IPC RTT already encompasses remote PAD + EdgeFace; avoid double-counting.
    val ipcOverhead = if (ipcRtt != null) (ipcRtt - remoteCompute).coerceAtLeast(0L) else 0L
    val accounted = scrfd + if (ipcRtt != null) maxOf(ipcRtt, remoteCompute) else remoteCompute
    val other = (total - accounted).coerceAtLeast(0L)
    return StageBreakdown(
        totalNs = total,
        scrfdNs = scrfd,
        padNs = pad,
        faceNs = face,
        ipcRttNs = ipcRtt,
        ipcOverheadNs = ipcOverhead,
        otherNs = other,
    )
}

@Composable
private fun LiveTelemetryDock(
    state: LiveState,
    backendMode: BackendMode,
    ipcConnected: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = EdgeVisionThemeTokens.colors
    val unitMs = stringResource(R.string.unit_ms)

    ConsolePanel(
        modifier = modifier,
        contentPadding = PaddingValues(12.dp),
    ) {
        // Decision strip: Liveness + Identity
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val (livenessValue, livenessTone, livenessCaption) = state.livenessDisplay()
            MetricCell(
                label = stringResource(R.string.live_liveness_label),
                value = livenessValue,
                caption = livenessCaption,
                tone = livenessTone,
                modifier = Modifier.weight(1f),
            )
            val (identityValue, identityTone, identityCaption) = state.identityDisplay()
            MetricCell(
                label = stringResource(R.string.live_identity_label),
                value = identityValue,
                caption = identityCaption,
                tone = identityTone,
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(Modifier.height(10.dp))
        HorizontalDivider(thickness = 1.dp, color = colors.border)
        Spacer(Modifier.height(8.dp))

        val sample = state.detectionSample
        val breakdown = sample?.stageBreakdown()

        SectionHeader(
            title = stringResource(R.string.live_stage_latency),
            trailingText = when {
                sample != null -> stringResource(R.string.live_stage_req, sample.requestId)
                state.model == InferenceStatus.READY -> stringResource(R.string.live_stage_awaiting)
                else -> stringResource(R.string.live_stage_idle)
            },
        )
        Spacer(Modifier.height(8.dp))

        // 3x2 grid keeps all stage timings legible in both EN & zh-CN without clipping
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            StageTimingChip(
                label = stringResource(R.string.live_stage_total),
                value = formatMsValue(breakdown?.totalNs),
                unit = unitMs,
                accentColor = colors.textPrimary,
                modifier = Modifier.weight(1f),
            )
            StageTimingChip(
                label = stringResource(R.string.live_stage_scrfd),
                value = formatMsValue(sample?.detectionLatencyNs),
                unit = unitMs,
                accentColor = colors.accent,
                modifier = Modifier.weight(1f),
            )
            StageTimingChip(
                label = stringResource(R.string.live_stage_pad),
                value = formatMsValue(sample?.padLatencyNs),
                unit = unitMs,
                accentColor = colors.warning,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            StageTimingChip(
                label = stringResource(R.string.live_stage_face),
                value = formatMsValue(sample?.recognitionLatencyNs),
                unit = unitMs,
                accentColor = colors.success,
                modifier = Modifier.weight(1f),
            )
            StageTimingChip(
                label = stringResource(R.string.live_stage_other),
                value = formatMsValue(breakdown?.otherNs),
                unit = unitMs,
                accentColor = colors.borderStrong,
                modifier = Modifier.weight(1f),
            )
            StageTimingChip(
                label = stringResource(R.string.live_stage_ipc),
                value = formatMsValue(breakdown?.ipcRttNs),
                unit = unitMs,
                accentColor = if (backendMode == BackendMode.Remote && ipcConnected) IpcOverheadTint else colors.textMuted,
                modifier = Modifier.weight(1f),
            )
        }

        if (breakdown != null && breakdown.totalNs > 0L) {
            Spacer(Modifier.height(8.dp))
            StageProportionBar(breakdown = breakdown, modifier = Modifier.fillMaxWidth())
            if (breakdown.ipcRttNs != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.live_stage_ipc_note),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun StageTimingChip(
    label: String,
    value: String,
    unit: String,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    val colors = EdgeVisionThemeTokens.colors
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(5.dp))
            .background(colors.surfaceRecessed)
            .border(1.dp, colors.border, RoundedCornerShape(5.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .clip(RoundedCornerShape(1.dp))
                    .background(accentColor),
            )
            Text(
                text = label,
                style = EdgeVisionThemeTokens.mono.micro,
                color = colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = value,
                style = EdgeVisionThemeTokens.mono.metricSmall,
                color = if (value == "—") colors.textMuted else colors.textPrimary,
                maxLines = 1,
                softWrap = false,
            )
            if (value != "—") {
                Text(
                    text = unit,
                    style = EdgeVisionThemeTokens.mono.micro,
                    color = colors.textMuted,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun StageProportionBar(
    breakdown: StageBreakdown,
    modifier: Modifier = Modifier,
) {
    val colors = EdgeVisionThemeTokens.colors
    val sum = (breakdown.scrfdNs + breakdown.padNs + breakdown.faceNs + breakdown.ipcOverheadNs + breakdown.otherNs)
        .coerceAtLeast(1L)

    Row(
        modifier = modifier
            .height(5.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(colors.surfaceRecessed),
        horizontalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        if (breakdown.scrfdNs > 0L) {
            Box(
                Modifier
                    .weight(breakdown.scrfdNs.toFloat() / sum.toFloat())
                    .fillMaxHeight()
                    .background(colors.accent),
            )
        }
        if (breakdown.padNs > 0L) {
            Box(
                Modifier
                    .weight(breakdown.padNs.toFloat() / sum.toFloat())
                    .fillMaxHeight()
                    .background(colors.warning),
            )
        }
        if (breakdown.faceNs > 0L) {
            Box(
                Modifier
                    .weight(breakdown.faceNs.toFloat() / sum.toFloat())
                    .fillMaxHeight()
                    .background(colors.success),
            )
        }
        if (breakdown.ipcOverheadNs > 0L) {
            Box(
                Modifier
                    .weight(breakdown.ipcOverheadNs.toFloat() / sum.toFloat())
                    .fillMaxHeight()
                    .background(IpcOverheadTint),
            )
        }
        if (breakdown.otherNs > 0L) {
            Box(
                Modifier
                    .weight(breakdown.otherNs.toFloat() / sum.toFloat())
                    .fillMaxHeight()
                    .background(colors.borderStrong),
            )
        }
    }
}

@Composable
private fun CameraStatus.badgeInfo(): Pair<String, StatusTone> = when (this) {
    CameraStatus.Preview -> stringResource(R.string.live_cam_live) to StatusTone.Success
    CameraStatus.Starting -> stringResource(R.string.live_cam_starting) to StatusTone.Warning
    CameraStatus.PermissionRequired -> stringResource(R.string.live_cam_no_permission) to StatusTone.Warning
    CameraStatus.Failed -> stringResource(R.string.live_cam_failed) to StatusTone.Danger
}

@Composable
private fun InferenceStatus.modelBadgeInfo(): Pair<String, StatusTone> = when (this) {
    InferenceStatus.READY -> stringResource(R.string.live_model_ready) to StatusTone.Success
    InferenceStatus.MODEL_UNAVAILABLE -> stringResource(R.string.live_model_unavailable) to StatusTone.Warning
    InferenceStatus.DISCONNECTED -> stringResource(R.string.live_model_disconnected) to StatusTone.Danger
    InferenceStatus.TIMEOUT -> stringResource(R.string.live_model_timeout) to StatusTone.Warning
    InferenceStatus.FAILED -> stringResource(R.string.live_model_failed) to StatusTone.Danger
}

@Composable
private fun LiveState.detectionBadgeInfo(): Pair<String, StatusTone> {
    val faces = detections ?: return stringResource(R.string.live_det_no_inference) to StatusTone.Neutral
    return when (faces.size) {
        0 -> stringResource(R.string.live_det_zero_faces) to StatusTone.Neutral
        1 -> {
            val pct = String.format(Locale.ROOT, "%.0f%%", faces.first().confidence * 100f)
            stringResource(R.string.live_det_single_face, pct) to StatusTone.Accent
        }
        else -> stringResource(R.string.live_det_multi_face, faces.size) to StatusTone.Warning
    }
}

private data class DecisionDisplay(
    val value: String,
    val tone: StatusTone,
    val caption: String,
)

@Composable
private fun LiveState.livenessDisplay(): DecisionDisplay {
    val dash = stringResource(R.string.value_unavailable)
    if (model != InferenceStatus.READY) {
        return DecisionDisplay(dash, StatusTone.Neutral, stringResource(R.string.live_caption_model_not_ready))
    }
    val status = analysisStatus
    if (status == null) {
        return when {
            detections == null -> DecisionDisplay(dash, StatusTone.Neutral, stringResource(R.string.live_caption_awaiting_inference))
            detections.isEmpty() -> DecisionDisplay(stringResource(R.string.live_state_idle), StatusTone.Neutral, stringResource(R.string.live_caption_no_face))
            detections.size > 1 -> DecisionDisplay(stringResource(R.string.live_state_gated), StatusTone.Warning, stringResource(R.string.live_caption_single_face_required))
            else -> DecisionDisplay(stringResource(R.string.live_state_pending), StatusTone.Warning, stringResource(R.string.live_caption_running_pad))
        }
    }
    val scoreSuffix = liveScore?.let {
        stringResource(R.string.live_caption_score, String.format(Locale.ROOT, "%.0f%%", it * 100f))
    }
    return when (padState) {
        PadState.CONFIRMED -> DecisionDisplay(
            stringResource(R.string.live_state_live),
            StatusTone.Success,
            scoreSuffix ?: stringResource(R.string.live_caption_confirmed),
        )
        PadState.REJECTED -> DecisionDisplay(
            stringResource(R.string.live_state_rejected),
            StatusTone.Danger,
            scoreSuffix ?: stringResource(R.string.live_caption_attack),
        )
        PadState.PENDING -> DecisionDisplay(
            stringResource(R.string.live_state_pending),
            StatusTone.Warning,
            scoreSuffix ?: stringResource(R.string.live_caption_confirming_frames),
        )
        null -> when (status) {
            InferenceStatus.TIMEOUT -> DecisionDisplay(stringResource(R.string.live_state_timeout), StatusTone.Warning, stringResource(R.string.live_caption_backend_deadline))
            InferenceStatus.DISCONNECTED -> DecisionDisplay(stringResource(R.string.live_state_offline), StatusTone.Danger, stringResource(R.string.live_caption_service_unbound))
            InferenceStatus.MODEL_UNAVAILABLE -> DecisionDisplay(stringResource(R.string.live_state_no_model), StatusTone.Warning, stringResource(R.string.live_caption_pad_missing))
            InferenceStatus.FAILED -> DecisionDisplay(stringResource(R.string.live_state_failed), StatusTone.Danger, stringResource(R.string.live_caption_inference_error))
            InferenceStatus.READY -> DecisionDisplay(dash, StatusTone.Neutral, stringResource(R.string.live_caption_no_decision))
        }
    }
}

@Composable
private fun LiveState.identityDisplay(): DecisionDisplay {
    val dash = stringResource(R.string.value_unavailable)
    if (model != InferenceStatus.READY) {
        return DecisionDisplay(dash, StatusTone.Neutral, stringResource(R.string.live_caption_model_not_ready))
    }
    return when {
        (detections?.size ?: 0) > 1 -> DecisionDisplay(stringResource(R.string.focus_multiple),
            StatusTone.Warning, stringResource(R.string.focus_hint))
        confirming -> DecisionDisplay(stringResource(R.string.pose_confirming), StatusTone.Warning, stringResource(R.string.live_caption_confirming_frames))
        isLive == true && identity != null -> DecisionDisplay(identity, StatusTone.Success, stringResource(R.string.live_caption_matched))
        isLive == true -> DecisionDisplay(stringResource(R.string.live_state_unknown), StatusTone.Accent, stringResource(R.string.live_caption_no_match))
        padState == PadState.REJECTED -> DecisionDisplay(stringResource(R.string.live_state_blocked), StatusTone.Danger, stringResource(R.string.live_caption_pad_rejected))
        padState == PadState.PENDING -> DecisionDisplay(stringResource(R.string.live_state_gated), StatusTone.Warning, stringResource(R.string.live_caption_awaiting_gate))
        detections != null && detections.isEmpty() -> DecisionDisplay(dash, StatusTone.Neutral, stringResource(R.string.live_caption_no_face))
        else -> DecisionDisplay(dash, StatusTone.Neutral, stringResource(R.string.live_caption_awaiting_confirm))
    }
}
