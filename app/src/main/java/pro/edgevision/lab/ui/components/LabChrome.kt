package pro.edgevision.lab.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import pro.edgevision.lab.BackendMode
import pro.edgevision.lab.LabPage
import pro.edgevision.lab.R
import pro.edgevision.lab.ui.i18n.AppLanguage
import pro.edgevision.lab.ui.theme.EdgeVisionThemeTokens

@Composable
fun LabTopBar(
    page: LabPage,
    backendMode: BackendMode,
    ipcConnected: Boolean,
    language: AppLanguage,
    onToggleLanguage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EdgeVisionThemeTokens.colors
    val langSwitchCd = stringResource(R.string.lang_switch_cd)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.canvas)
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 3.dp, height = 18.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(colors.accent),
                )
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.textPrimary,
                            maxLines = 1,
                            softWrap = false,
                        )
                        Text(
                            text = "/ ${page.localizedLabel()}",
                            style = EdgeVisionThemeTokens.mono.micro,
                            color = colors.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (page != LabPage.Live) {
                        Text(
                            text = stringResource(R.string.app_subtitle),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val (badgeLabel, badgeTone) = when {
                    backendMode == BackendMode.Remote && ipcConnected ->
                        stringResource(R.string.backend_badge_remote_ipc) to StatusTone.Success
                    backendMode == BackendMode.Remote ->
                        stringResource(R.string.backend_badge_remote_off) to StatusTone.Warning
                    ipcConnected ->
                        stringResource(R.string.backend_badge_local_ipc) to StatusTone.Accent
                    else ->
                        stringResource(R.string.backend_badge_local) to StatusTone.Accent
                }
                StatusBadge(label = badgeLabel, tone = badgeTone)
                LanguageToggleChip(
                    language = language,
                    contentDescriptionText = langSwitchCd,
                    onClick = onToggleLanguage,
                )
            }
        }
        HorizontalDivider(thickness = 1.dp, color = colors.border)
    }
}

@Composable
private fun LanguageToggleChip(
    language: AppLanguage,
    contentDescriptionText: String,
    onClick: () -> Unit,
) {
    val colors = EdgeVisionThemeTokens.colors
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(colors.surfaceElevated)
            .border(1.dp, colors.borderStrong, RoundedCornerShape(4.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = contentDescriptionText }
            .padding(horizontal = 7.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = "中",
            style = EdgeVisionThemeTokens.mono.micro,
            color = if (language == AppLanguage.ZH_CN) colors.accent else colors.textMuted,
            softWrap = false,
        )
        Text(
            text = "/",
            style = EdgeVisionThemeTokens.mono.micro,
            color = colors.textMuted,
            softWrap = false,
        )
        Text(
            text = "EN",
            style = EdgeVisionThemeTokens.mono.micro,
            color = if (language == AppLanguage.EN) colors.accent else colors.textMuted,
            softWrap = false,
        )
    }
}

@Composable
fun LabBottomNavBar(
    currentPage: LabPage,
    onSelectPage: (LabPage) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EdgeVisionThemeTokens.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.surfaceElevated)
            .navigationBarsPadding(),
    ) {
        HorizontalDivider(thickness = 1.dp, color = colors.border)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (page in LabPage.entries) {
                val isSelected = page == currentPage
                val icon = page.icon()
                val label = page.localizedLabel()
                val description = page.localizedContentDescription()
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(role = Role.Tab) { onSelectPage(page) }
                        .semantics {
                            selected = isSelected
                            contentDescription = description
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .width(24.dp)
                            .height(2.dp)
                            .clip(RoundedCornerShape(1.dp))
                            .background(if (isSelected) colors.accent else Color.Transparent),
                    )
                    Spacer(Modifier.height(6.dp))
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (isSelected) colors.accent else colors.textMuted,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        color = if (isSelected) colors.textPrimary else colors.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun LabPage.localizedLabel(): String = when (this) {
    LabPage.Live -> stringResource(R.string.nav_live)
    LabPage.People -> stringResource(R.string.nav_people)
    LabPage.System -> stringResource(R.string.nav_system)
    LabPage.Benchmark -> stringResource(R.string.nav_benchmark)
}

@Composable
private fun LabPage.localizedContentDescription(): String = when (this) {
    LabPage.Live -> stringResource(R.string.nav_live_cd)
    LabPage.People -> stringResource(R.string.nav_people_cd)
    LabPage.System -> stringResource(R.string.nav_system_cd)
    LabPage.Benchmark -> stringResource(R.string.nav_benchmark_cd)
}

private fun LabPage.icon(): ImageVector = when (this) {
    LabPage.Live -> ConsoleIcons.LiveViewfinder
    LabPage.People -> ConsoleIcons.PeopleRegistry
    LabPage.System -> ConsoleIcons.SystemTelemetry
    LabPage.Benchmark -> ConsoleIcons.BenchmarkGauge
}
