package pro.edgevision.lab.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import pro.edgevision.lab.R
import pro.edgevision.lab.ui.theme.EdgeVisionThemeTokens
import java.util.Locale

enum class StatusTone { Neutral, Accent, Success, Warning, Danger }

@Composable
fun StatusTone.foregroundColor(): Color {
    val c = EdgeVisionThemeTokens.colors
    return when (this) {
        StatusTone.Neutral -> c.textSecondary
        StatusTone.Accent -> c.accent
        StatusTone.Success -> c.success
        StatusTone.Warning -> c.warning
        StatusTone.Danger -> c.danger
    }
}

@Composable
fun StatusTone.containerColor(): Color {
    val c = EdgeVisionThemeTokens.colors
    return when (this) {
        StatusTone.Neutral -> c.surfaceElevated
        StatusTone.Accent -> c.accentMuted
        StatusTone.Success -> c.successMuted
        StatusTone.Warning -> c.warningMuted
        StatusTone.Danger -> c.dangerMuted
    }
}

@Composable
fun StatusTone.borderColor(): Color {
    val c = EdgeVisionThemeTokens.colors
    return when (this) {
        StatusTone.Neutral -> c.border
        StatusTone.Accent -> c.accentBorder
        StatusTone.Success -> c.success.copy(alpha = 0.35f)
        StatusTone.Warning -> c.warning.copy(alpha = 0.35f)
        StatusTone.Danger -> c.danger.copy(alpha = 0.40f)
    }
}

@Composable
fun StatusIndicatorDot(
    tone: StatusTone,
    modifier: Modifier = Modifier,
    size: Dp = 7.dp,
) {
    val fg = tone.foregroundColor()
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(fg),
    )
}

@Composable
fun StatusBadge(
    label: String,
    tone: StatusTone,
    modifier: Modifier = Modifier,
    showDot: Boolean = true,
) {
    val fg = tone.foregroundColor()
    val bg = tone.containerColor()
    val border = tone.borderColor()
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(4.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (showDot) {
            StatusIndicatorDot(tone = tone, size = 6.dp)
        }
        Text(
            text = label,
            style = EdgeVisionThemeTokens.mono.micro,
            color = fg,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailingText: String? = null,
    trailingBadge: (@Composable () -> Unit)? = null,
) {
    val colors = EdgeVisionThemeTokens.colors
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = title.uppercase(Locale.ROOT),
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = colors.textSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        when {
            trailingBadge != null -> Box(Modifier.wrapContentWidth(unbounded = false)) {
                trailingBadge()
            }
            trailingText != null -> Text(
                text = trailingText,
                style = EdgeVisionThemeTokens.mono.micro,
                color = colors.textMuted,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun ConsolePanel(
    modifier: Modifier = Modifier,
    elevated: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(14.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = EdgeVisionThemeTokens.colors
    val shape = MaterialTheme.shapes.medium
    Column(
        modifier = modifier
            .clip(shape)
            .background(if (elevated) colors.surfaceElevated else colors.surface)
            .border(1.dp, colors.border, shape)
            .padding(contentPadding),
        content = content,
    )
}

@Composable
fun MetricCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    unit: String? = null,
    caption: String? = null,
    tone: StatusTone = StatusTone.Neutral,
) {
    val colors = EdgeVisionThemeTokens.colors
    val valueColor = when (tone) {
        StatusTone.Neutral -> colors.textPrimary
        else -> tone.foregroundColor()
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(colors.surfaceRecessed)
            .border(1.dp, colors.border, RoundedCornerShape(6.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = label.uppercase(Locale.ROOT),
            style = MaterialTheme.typography.labelSmall,
            color = colors.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = value,
                style = EdgeVisionThemeTokens.mono.metricLarge,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (unit != null) {
                Text(
                    text = unit,
                    style = EdgeVisionThemeTokens.mono.micro,
                    color = colors.textMuted,
                    modifier = Modifier.padding(bottom = 2.dp),
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        if (caption != null) {
            Text(
                text = caption,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun TelemetryRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    tone: StatusTone = StatusTone.Neutral,
    showDivider: Boolean = true,
) {
    val colors = EdgeVisionThemeTokens.colors
    val valueColor = when (tone) {
        StatusTone.Neutral -> colors.textPrimary
        else -> tone.foregroundColor()
    }
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary,
                modifier = Modifier.weight(1f).padding(end = 12.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                style = EdgeVisionThemeTokens.mono.metricMedium,
                color = valueColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (showDivider) {
            HorizontalDivider(thickness = 1.dp, color = colors.border.copy(alpha = 0.65f))
        }
    }
}

@Composable
fun StateBanner(
    title: String,
    detail: String,
    tone: StatusTone,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val colors = EdgeVisionThemeTokens.colors
    val fg = tone.foregroundColor()
    val shape = MaterialTheme.shapes.medium
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(tone.containerColor())
            .border(1.dp, tone.borderColor(), shape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = fg,
                    modifier = Modifier.size(18.dp),
                )
            } else {
                StatusIndicatorDot(tone = tone, size = 7.dp)
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = colors.textPrimary,
            )
        }
        Text(
            text = detail,
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(2.dp))
            OutlinedButton(
                onClick = onAction,
                shape = RoundedCornerShape(6.dp),
                border = BorderStroke(1.dp, tone.borderColor()),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = fg),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Text(actionLabel, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
fun <T> SegmentedOptionRow(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EdgeVisionThemeTokens.colors
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(colors.surfaceRecessed)
            .border(1.dp, colors.border, RoundedCornerShape(6.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        for ((option, label) in options) {
            val isSelected = option == selected
            val cd = stringResource(R.string.select_option_cd, label)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (isSelected) colors.accentMuted else Color.Transparent)
                    .border(
                        width = if (isSelected) 1.dp else 0.dp,
                        color = if (isSelected) colors.accentBorder else Color.Transparent,
                        shape = RoundedCornerShape(4.dp),
                    )
                    .clickable(role = Role.RadioButton) { onSelect(option) }
                    .semantics { contentDescription = cd }
                    .padding(vertical = 8.dp, horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = EdgeVisionThemeTokens.mono.metricSmall,
                    color = if (isSelected) colors.accent else colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

fun formatDurationNs(ns: Long?): String {
    if (ns == null) return "—"
    val ms = ns / 1_000_000.0
    return when {
        ms >= 100.0 -> String.format(Locale.ROOT, "%.0f ms", ms)
        ms >= 1.0 -> String.format(Locale.ROOT, "%.1f ms", ms)
        ns >= 1_000L -> String.format(Locale.ROOT, "%.0f µs", ns / 1_000.0)
        else -> "$ns ns"
    }
}

fun formatMsValue(ns: Long?): String =
    if (ns == null) "—" else String.format(Locale.ROOT, "%.1f", ns / 1_000_000.0)
