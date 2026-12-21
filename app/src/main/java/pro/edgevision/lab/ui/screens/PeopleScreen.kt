package pro.edgevision.lab.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import pro.edgevision.lab.PeopleState
import pro.edgevision.lab.Appearance
import pro.edgevision.lab.R
import pro.edgevision.lab.ui.components.*
import pro.edgevision.lab.ui.theme.EdgeVisionThemeTokens
import java.util.Locale

@Composable
fun PeopleScreen(
    state: PeopleState,
    onEnroll: (String) -> Unit,
    onDelete: (String) -> Unit,
    modifier: Modifier = Modifier,
    onBeginPoses: (String, Boolean, Appearance) -> Unit = { _, _, _ -> },
) {
    val colors = EdgeVisionThemeTokens.colors
    var draftName by remember { mutableStateOf("") }
    var selectedName by remember { mutableStateOf<String?>(null) }

    var look by remember { mutableStateOf(Appearance.DEFAULT) }
    var deleteTarget by remember { mutableStateOf<String?>(null) }
    val people = state.enrolledNames
    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(stringResource(R.string.look_delete_title, target)) },
            text = { Text(stringResource(R.string.look_delete_detail)) },
            confirmButton = {
                TextButton(onClick = {
                    deleteTarget = null
                    onDelete(target)
                }) { Text(stringResource(R.string.look_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text(stringResource(android.R.string.cancel)) }
            },
        )
    }
    LaunchedEffect(people) {
        if (selectedName != null && people?.contains(selectedName) != true) {
            selectedName = null
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvas)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Store status header — never claims encryption key is created/verified merely from empty store read
        ConsolePanel {
            SectionHeader(
                title = stringResource(R.string.people_section_registry),
                trailingBadge = {
                    when {
                        people == null -> StatusBadge(
                            label = stringResource(R.string.people_badge_unavailable),
                            tone = StatusTone.Warning,
                        )
                        people.isEmpty() -> StatusBadge(
                            label = stringResource(R.string.people_badge_empty),
                            tone = StatusTone.Neutral,
                        )
                        else -> StatusBadge(
                            label = stringResource(R.string.people_badge_connected),
                            tone = StatusTone.Success,
                        )
                    }
                },
            )
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                MetricCell(
                    label = stringResource(R.string.people_metric_enrolled),
                    value = people?.size?.toString() ?: stringResource(R.string.value_unavailable),
                    tone = if (people != null && people.isNotEmpty()) StatusTone.Accent else StatusTone.Neutral,
                    caption = when {
                        people == null -> stringResource(R.string.people_caption_not_ready)
                        people.isEmpty() -> stringResource(R.string.people_caption_empty)
                        else -> stringResource(R.string.people_caption_stored)
                    },
                    modifier = Modifier.weight(1f),
                )
                MetricCell(
                    label = stringResource(R.string.people_metric_selected),
                    value = selectedName ?: stringResource(R.string.people_selected_none),
                    tone = if (selectedName != null) StatusTone.Success else StatusTone.Neutral,
                    caption = if (selectedName != null) {
                        stringResource(R.string.people_caption_inspect)
                    } else {
                        stringResource(R.string.people_caption_select)
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // Enrollment section
        ConsolePanel {
            SectionHeader(
                title = stringResource(R.string.people_section_enroll),
                trailingText = stringResource(R.string.people_enroll_window),
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.people_enroll_hint),
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = draftName,
                onValueChange = { draftName = it.take(40) },
                enabled = people != null,
                label = { Text(stringResource(R.string.people_label_input)) },
                placeholder = { Text(stringResource(R.string.people_label_placeholder), color = colors.textMuted) },
                singleLine = true,
                shape = RoundedCornerShape(6.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = colors.accent,
                    unfocusedBorderColor = colors.borderStrong,
                    disabledBorderColor = colors.border,
                    focusedContainerColor = colors.surfaceRecessed,
                    unfocusedContainerColor = colors.surfaceRecessed,
                    disabledContainerColor = colors.surfaceRecessed,
                    focusedLabelColor = colors.accent,
                    unfocusedLabelColor = colors.textSecondary,
                    cursorColor = colors.accent,
                    focusedTextColor = colors.textPrimary,
                    unfocusedTextColor = colors.textPrimary,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            val label = draftName.trim()
            val existing = people?.firstOrNull { it.equals(label, ignoreCase = true) }
            val saved = state.appearances[existing].orEmpty()
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Appearance.entries.forEach { option ->
                    FilterChip(
                        selected = look == option,
                        onClick = { look = option },
                        label = { Text(appearanceName(option)) },
                    )
                }
            }
            if (saved.isNotEmpty()) {
                val names = saved.map { appearanceName(it) }.joinToString(" / ")
                Text(stringResource(R.string.look_saved, names), style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { onBeginPoses(existing ?: label, existing != null, look) },
                modifier = Modifier.fillMaxWidth(),
                enabled = people != null && label.isNotEmpty(),
                shape = RoundedCornerShape(8.dp),
            ) {
                Text(stringResource(when {
                    existing == null -> R.string.pose_begin
                    look in saved -> R.string.pose_replace
                    else -> R.string.look_append
                }))
            }
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(if (existing == null) R.string.pose_hint else R.string.pose_update_hint),
                style = MaterialTheme.typography.bodySmall, color = colors.textSecondary,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                Button(
                    onClick = {
                        val trimmed = draftName.trim()
                        if (trimmed.isNotEmpty()) {
                            onEnroll(trimmed)
                            draftName = ""
                        }
                    },
                    enabled = people != null && label.isNotBlank() && existing == null && look == Appearance.DEFAULT,
                    shape = RoundedCornerShape(6.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accent,
                        contentColor = Color(0xFF04131D),
                        disabledContainerColor = colors.surfaceElevated,
                        disabledContentColor = colors.textMuted,
                    ),
                ) {
                    Text(stringResource(R.string.people_btn_enroll), style = MaterialTheme.typography.labelLarge)
                }
            }

            state.message?.let { rawMessage ->
                Spacer(Modifier.height(10.dp))
                val (localizedMessage, tone) = localizePeopleMessage(rawMessage)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(tone.containerColor())
                        .border(1.dp, tone.borderColor(), RoundedCornerShape(6.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StatusIndicatorDot(tone = tone, size = 6.dp)
                    Text(
                        text = localizedMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = tone.foregroundColor(),
                    )
                }
            }
        }

        // Enrolled identities list / empty / unavailable states
        when {
            people == null -> {
                StateBanner(
                    title = stringResource(R.string.people_unavailable_title),
                    detail = stringResource(R.string.people_unavailable_detail),
                    tone = StatusTone.Warning,
                    icon = ConsoleIcons.WarningTriangle,
                )
            }
            people.isEmpty() -> {
                StateBanner(
                    title = stringResource(R.string.people_empty_title),
                    detail = stringResource(R.string.people_empty_detail),
                    tone = StatusTone.Neutral,
                    icon = ConsoleIcons.PeopleRegistry,
                )
            }
            else -> {
                ConsolePanel(contentPadding = PaddingValues(0.dp)) {
                    Box(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                        SectionHeader(
                            title = stringResource(R.string.people_section_templates),
                            trailingText = stringResource(R.string.people_templates_total, people.size),
                        )
                    }
                    HorizontalDivider(thickness = 1.dp, color = colors.border)
                    people.forEachIndexed { index, person ->
                        val isSelected = person == selectedName
                        IdentityRow(
                            index = index + 1,
                            name = person,
                            isSelected = isSelected,
                            onSelect = {
                                selectedName = if (isSelected) null else person
                                if (!isSelected) draftName = person
                            },
                            onDelete = { deleteTarget = person },
                            showDivider = index < people.lastIndex,
                        )
                    }
                }

                selectedName?.let { active ->
                    ConsolePanel(elevated = true) {
                        SectionHeader(
                            title = stringResource(R.string.people_section_selected),
                            trailingBadge = {
                                StatusBadge(label = stringResource(R.string.people_badge_active), tone = StatusTone.Accent)
                            },
                        )
                        Spacer(Modifier.height(8.dp))
                        TelemetryRow(label = stringResource(R.string.people_row_label), value = active)
                        TelemetryRow(
                            label = stringResource(R.string.people_row_storage),
                            value = stringResource(R.string.people_row_storage_value),
                            showDivider = false,
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = { deleteTarget = active },
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(1.dp, colors.danger.copy(alpha = 0.45f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.danger),
                        ) {
                            Icon(
                                imageVector = ConsoleIcons.TrashDelete,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.people_btn_remove), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun appearanceName(look: Appearance) = stringResource(when (look) {
    Appearance.DEFAULT -> R.string.look_default
    Appearance.GLASSES -> R.string.look_glasses
    Appearance.NO_GLASSES -> R.string.look_without
})

@Composable
private fun localizePeopleMessage(raw: String): Pair<String, StatusTone> = when (raw) {
    "Original identity not verified." -> stringResource(R.string.pose_mismatch) to StatusTone.Warning
    "Pose capture expired." -> stringResource(R.string.pose_expired) to StatusTone.Warning
    "Enrolled." -> stringResource(R.string.people_msg_enrolled) to StatusTone.Success
    "Deleted." -> stringResource(R.string.people_msg_deleted) to StatusTone.Neutral
    "Identity store unavailable." -> stringResource(R.string.people_msg_unavailable) to StatusTone.Danger
    "Confirm a live face on Live, then return here within 15 seconds." ->
        stringResource(R.string.people_msg_confirm_live) to StatusTone.Warning
    "Capture a valid live face before enrolling." ->
        stringResource(R.string.people_msg_invalid_face) to StatusTone.Warning
    "Enter a name of 1 to 40 characters." ->
        stringResource(R.string.people_msg_invalid_name) to StatusTone.Warning
    "That name is already enrolled." ->
        stringResource(R.string.people_msg_duplicate_name) to StatusTone.Warning
    "A similar face is already enrolled." ->
        stringResource(R.string.people_msg_duplicate_face) to StatusTone.Warning
    else -> raw to StatusTone.Warning
}

@Composable
private fun IdentityRow(
    index: Int,
    name: String,
    isSelected: Boolean,
    onSelect: () -> Unit,
    onDelete: () -> Unit,
    showDivider: Boolean,
) {
    val colors = EdgeVisionThemeTokens.colors
    val identityCd = stringResource(R.string.people_identity_cd, name)
    val deleteCd = stringResource(R.string.people_delete_cd, name)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isSelected) colors.accentMuted else Color.Transparent)
            .clickable(role = Role.Button, onClick = onSelect)
            .semantics {
                selected = isSelected
                contentDescription = identityCd
            },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f),
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (isSelected) colors.accent.copy(alpha = 0.2f) else colors.surfaceRecessed)
                        .border(1.dp, if (isSelected) colors.accentBorder else colors.border, RoundedCornerShape(4.dp))
                        .padding(horizontal = 7.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = String.format(Locale.ROOT, "#%02d", index),
                        style = EdgeVisionThemeTokens.mono.micro,
                        color = if (isSelected) colors.accent else colors.textMuted,
                    )
                }
                Text(
                    text = name,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier
                    .size(36.dp)
                    .semantics { contentDescription = deleteCd },
            ) {
                Icon(
                    imageVector = ConsoleIcons.TrashDelete,
                    contentDescription = null,
                    tint = colors.textSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        if (showDivider) {
            HorizontalDivider(thickness = 1.dp, color = colors.border.copy(alpha = 0.7f))
        }
    }
}
