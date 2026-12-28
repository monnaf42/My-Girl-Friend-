package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.SensitiveInfoGuard
import com.example.data.StyleCategory
import com.example.data.StyleNote
import com.example.ui.components.AmbientSparkleBackdrop
import com.example.ui.theme.AccentPink
import com.example.ui.theme.AccentPurple
import com.example.ui.theme.BorderBright
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.ErrorSoft
import com.example.ui.theme.HindSiliguriFontFamily
import com.example.ui.theme.MidnightBg
import com.example.ui.theme.SuccessSoft
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.SurfaceGlass
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.fontFamilyForText

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StyleScreen(
    styleNotes: List<StyleNote>,
    learnStyleEnabled: Boolean,
    onBack: () -> Unit,
    onToggleLearnStyle: () -> Unit,
    onAddStyleNote: (StyleCategory, String) -> Unit,
    onUpdateStyleNote: (StyleNote, StyleCategory, String) -> Unit,
    onDeleteStyleNote: (StyleNote) -> Unit,
    onClearAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    var showEditor by remember { mutableStateOf(false) }
    var editingNote by remember { mutableStateOf<StyleNote?>(null) }
    var showResetDialog by remember { mutableStateOf(false) }

    val grouped = remember(styleNotes) {
        styleNotes.groupBy { StyleCategory.fromName(it.category) }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MidnightBg)
    ) {
        AmbientSparkleBackdrop(accentStart = AccentPink, accentEnd = AccentPurple)

        Column(modifier = Modifier.fillMaxSize()) {
            // Glassmorphism Header
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SurfaceGlass)
                    .windowInsetsPadding(WindowInsets.statusBars)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 8.dp)
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("style_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = TextPrimary
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "My Style • আমার স্টাইল",
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.Bold,
                                fontFamily = HindSiliguriFontFamily
                            ),
                            color = TextPrimary
                        )
                        Text(
                            text = "${styleNotes.size} style traits learned locally",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                    }
                    if (styleNotes.isNotEmpty()) {
                        IconButton(
                            onClick = { showResetDialog = true },
                            modifier = Modifier.testTag("style_reset_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteSweep,
                                contentDescription = "Reset learned style",
                                tint = TextMuted
                            )
                        }
                    }
                }
                HorizontalDivider(color = BorderSubtle)
            }

            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 720.dp)
                    .align(Alignment.CenterHorizontally)
            ) {
                // Master Toggle Card
                item(key = "learn_toggle") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(SurfaceCard.copy(alpha = 0.94f))
                            .border(1.dp, AccentPink.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Learn My Style",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary
                            )
                            Text(
                                text = "Mirror your Bangla/Banglish mix, words, emojis & topics like a close friend.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = learnStyleEnabled,
                            onCheckedChange = { onToggleLearnStyle() },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = TextPrimary,
                                checkedTrackColor = AccentPink
                            ),
                            modifier = Modifier.testTag("style_master_switch")
                        )
                    }
                }

                // Privacy Card
                item(key = "style_privacy") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(SuccessSoft.copy(alpha = 0.10f))
                            .border(1.dp, SuccessSoft.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = null,
                            tint = SuccessSoft,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Stored only on your phone. Passwords, OTPs, PINs, emails & phone numbers are automatically excluded.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }

                if (styleNotes.isEmpty()) {
                    item(key = "style_empty") {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp, horizontal = 24.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Style,
                                contentDescription = null,
                                tint = AccentPink.copy(alpha = 0.7f),
                                modifier = Modifier.size(54.dp)
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = "এখনো তোমার স্টাইল শেখা শুরু হয়নি",
                                style = MaterialTheme.typography.titleMedium.copy(fontFamily = HindSiliguriFontFamily),
                                color = TextPrimary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Chat normally in Bangla, Banglish, or English—or tap + to add your preferred style manually.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                } else {
                    StyleCategory.entries.forEach { category ->
                        val items = grouped[category].orEmpty()
                        if (items.isNotEmpty()) {
                            item(key = "cat_${category.name}") {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(SurfaceCard.copy(alpha = 0.94f))
                                        .border(1.dp, BorderSubtle, RoundedCornerShape(18.dp))
                                        .padding(16.dp)
                                ) {
                                    Text(
                                        text = "${category.label} · ${category.labelBn}",
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontFamily = HindSiliguriFontFamily,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = AccentPink
                                    )
                                    Spacer(modifier = Modifier.height(10.dp))
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        items.forEach { note ->
                                            StyleTraitChip(
                                                note = note,
                                                onEdit = {
                                                    editingNote = note
                                                    showEditor = true
                                                },
                                                onDelete = { onDeleteStyleNote(note) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = {
                editingNote = null
                showEditor = true
            },
            containerColor = AccentPink,
            contentColor = TextPrimary,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(20.dp)
                .testTag("style_add_fab")
        ) {
            Icon(imageVector = Icons.Rounded.Add, contentDescription = "Add style note")
        }
    }

    if (showEditor) {
        StyleEditorDialog(
            initial = editingNote,
            onDismiss = { showEditor = false },
            onSave = { category, text ->
                val target = editingNote
                if (target == null) {
                    onAddStyleNote(category, text)
                } else {
                    onUpdateStyleNote(target, category, text)
                }
                showEditor = false
            }
        )
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            containerColor = SurfaceElevated,
            titleContentColor = TextPrimary,
            textContentColor = TextSecondary,
            title = { Text("Reset learned style?") },
            text = { Text("This deletes all learned words, emojis, language mix, and topic notes on this phone.") },
            confirmButton = {
                TextButton(onClick = {
                    showResetDialog = false
                    onClearAll()
                }) {
                    Text("Reset", color = ErrorSoft)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun StyleTraitChip(
    note: StyleNote,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(SurfaceElevated)
            .border(1.dp, AccentPurple.copy(alpha = 0.4f), RoundedCornerShape(50))
            .clickable(onClick = onEdit)
            .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
    ) {
        Text(
            text = note.note,
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = fontFamilyForText(note.note)
            ),
            color = TextPrimary
        )
        if (note.count > 1) {
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "×${note.count}",
                style = MaterialTheme.typography.labelSmall,
                color = AccentPink
            )
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .size(32.dp)
                .clip(CircleShape)
                .clickable(onClick = onDelete)
                .testTag("style_delete_${note.id}")
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Remove style note",
                tint = TextMuted,
                modifier = Modifier.size(15.dp)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StyleEditorDialog(
    initial: StyleNote?,
    onDismiss: () -> Unit,
    onSave: (StyleCategory, String) -> Unit
) {
    var draft by remember { mutableStateOf(initial?.note.orEmpty()) }
    var category by remember {
        mutableStateOf(
            initial?.let { StyleCategory.fromName(it.category) } ?: StyleCategory.WORDS
        )
    }
    var warning by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceElevated,
        titleContentColor = TextPrimary,
        title = {
            Text(if (initial == null) "Add Style Note" else "Edit Style Note")
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = {
                        draft = it
                        warning = null
                    },
                    label = { Text("Style trait or favorite phrase") },
                    placeholder = { Text("e.g., বন্ধু, ভাই, short & warm replies") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentPink,
                        unfocusedBorderColor = BorderBright,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    StyleCategory.entries.forEach { cat ->
                        val sel = cat == category
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (sel) AccentPink.copy(alpha = 0.25f) else SurfaceCard)
                                .border(
                                    1.dp,
                                    if (sel) AccentPink else BorderSubtle,
                                    RoundedCornerShape(50)
                                )
                                .clickable { category = cat }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = cat.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (sel) TextPrimary else TextSecondary
                            )
                        }
                    }
                }
                if (warning != null) {
                    Text(
                        text = warning.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = ErrorSoft
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val cleaned = draft.trim()
                if (cleaned.isEmpty()) {
                    warning = "Please enter a style note."
                } else if (SensitiveInfoGuard.containsSensitiveInfo(cleaned)) {
                    warning = "Passwords, OTPs, PINs, emails, phones, and private codes cannot be saved."
                } else {
                    onSave(category, cleaned)
                }
            }) {
                Text("Save", color = AccentPink)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TextSecondary)
            }
        }
    )
}
