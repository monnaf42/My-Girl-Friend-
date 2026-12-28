package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.CompanionPersona
import com.example.ui.AppDestination
import com.example.ui.theme.AccentPink
import com.example.ui.theme.AccentPurple
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.DeepVoid
import com.example.ui.theme.HindSiliguriFontFamily
import com.example.ui.theme.PrimaryGlowBrush
import com.example.ui.theme.SoftGlowHorizontalBrush
import com.example.ui.theme.SuccessSoft
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun SidebarContent(
    activePersona: CompanionPersona,
    destination: AppDestination,
    hasCustomApiKey: Boolean,
    memoryCount: Int = 0,
    styleCount: Int = 0,
    onSelectPersona: (CompanionPersona) -> Unit,
    onOpenLiveVoice: () -> Unit,
    onOpenMemory: () -> Unit = {},
    onOpenStyle: () -> Unit = {},
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .width(292.dp)
            .fillMaxHeight()
            .background(DeepVoid)
            .border(width = 1.dp, color = BorderSubtle.copy(alpha = 0.65f))
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .verticalScroll(rememberScrollState())
    ) {
        // Brand Identity Header
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 6.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(PrimaryGlowBrush)
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = TextPrimary,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(
                    text = stringResource(R.string.brand_full_title),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        brush = SoftGlowHorizontalBrush
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(R.string.brand_tagline),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        // Glowing Live Voice Action Card
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            AccentPurple.copy(alpha = 0.25f),
                            AccentPink.copy(alpha = 0.25f)
                        )
                    )
                )
                .border(1.dp, Brush.horizontalGradient(listOf(AccentPurple, AccentPink)), RoundedCornerShape(16.dp))
                .clickable(onClick = onOpenLiveVoice)
                .padding(horizontal = 16.dp, vertical = 14.dp)
                .testTag("sidebar_live_voice_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.GraphicEq,
                contentDescription = null,
                tint = AccentPink,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = "Start ${stringResource(R.string.nav_live_voice)}",
                style = MaterialTheme.typography.labelLarge,
                color = TextPrimary
            )
        }

        Spacer(modifier = Modifier.height(22.dp))

        Text(
            text = "COMPANIONS",
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted,
            modifier = Modifier.padding(start = 8.dp, bottom = 10.dp)
        )

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CompanionPersona.entries.forEach { persona ->
                val isSelected = destination == AppDestination.CHAT && activePersona == persona
                PersonaSidebarItem(
                    persona = persona,
                    selected = isSelected,
                    onClick = { onSelectPersona(persona) }
                )
            }
        }

        Spacer(modifier = Modifier.height(18.dp))
        HorizontalDivider(color = BorderSubtle)
        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = "PERSONALIZATION",
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted,
            modifier = Modifier.padding(start = 8.dp, bottom = 8.dp)
        )

        // Memory Row
        val memorySelected = destination == AppDestination.MEMORY
        SidebarToolRow(
            icon = Icons.Rounded.Psychology,
            title = "Memory • স্মৃতি",
            subtitle = if (memoryCount == 0) "Say “মনে রাখো …”" else "$memoryCount saved on device",
            selected = memorySelected,
            badgeCount = memoryCount,
            onClick = onOpenMemory,
            testTag = "sidebar_memory_button"
        )
        Spacer(modifier = Modifier.height(6.dp))

        // Style Row
        val styleSelected = destination == AppDestination.STYLE
        SidebarToolRow(
            icon = Icons.Rounded.Style,
            title = "My Style • স্টাইল",
            subtitle = if (styleCount == 0) "Learns how you talk" else "$styleCount traits learned",
            selected = styleSelected,
            badgeCount = styleCount,
            onClick = onOpenStyle,
            testTag = "sidebar_style_button"
        )
        Spacer(modifier = Modifier.height(6.dp))

        // Settings Row
        val settingsSelected = destination == AppDestination.SETTINGS
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(if (settingsSelected) SurfaceElevated else Color.Transparent)
                .border(
                    width = 1.dp,
                    color = if (settingsSelected) AccentPurple.copy(alpha = 0.55f) else Color.Transparent,
                    shape = RoundedCornerShape(14.dp)
                )
                .clickable(onClick = onOpenSettings)
                .padding(horizontal = 12.dp, vertical = 13.dp)
                .testTag("sidebar_settings_button")
        ) {
            Icon(
                imageVector = Icons.Outlined.Settings,
                contentDescription = null,
                tint = if (settingsSelected) AccentPink else TextSecondary,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.nav_settings),
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary
                )
                Text(
                    text = if (hasCustomApiKey) "Personal API key active" else "Built-in Gemini AI",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
            }
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(SuccessSoft)
            )
        }

        Spacer(modifier = Modifier.weight(1f, fill = true))
        Spacer(modifier = Modifier.height(16.dp))

        // Safety & Privacy Pill
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(SurfaceCard.copy(alpha = 0.8f))
                .border(1.dp, BorderSubtle, RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Shield,
                contentDescription = null,
                tint = SuccessSoft,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Safe, legal & private on device",
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted
            )
        }
    }
}

@Composable
private fun SidebarToolRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    selected: Boolean,
    badgeCount: Int,
    onClick: () -> Unit,
    testTag: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) SurfaceElevated else Color.Transparent)
            .border(
                width = 1.dp,
                color = if (selected) AccentPurple.copy(alpha = 0.55f) else Color.Transparent,
                shape = RoundedCornerShape(14.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp)
            .testTag(testTag)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) AccentPink else TextSecondary,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontFamily = HindSiliguriFontFamily),
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = HindSiliguriFontFamily),
                color = TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (badgeCount > 0) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(AccentPurple.copy(alpha = 0.25f))
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Text(
                    text = if (badgeCount > 99) "99+" else badgeCount.toString(),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = AccentPink
                )
            }
        }
    }
}

@Composable
private fun PersonaSidebarItem(
    persona: CompanionPersona,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(
                if (selected) {
                    Brush.horizontalGradient(
                        listOf(
                            persona.accentStart.copy(alpha = 0.18f),
                            persona.accentEnd.copy(alpha = 0.10f)
                        )
                    )
                } else {
                    Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))
                }
            )
            .border(
                width = 1.dp,
                color = if (selected) persona.accentStart.copy(alpha = 0.55f) else Color.Transparent,
                shape = RoundedCornerShape(16.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp)
            .testTag("persona_item_${persona.id}")
    ) {
        PersonaAvatar(
            persona = persona,
            size = 42.dp,
            showOnlineDot = selected,
            ringWidth = if (selected) 2.dp else 1.dp
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = persona.displayName,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold
                    ),
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = persona.banglaName,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = HindSiliguriFontFamily),
                    color = if (selected) persona.accentEnd else TextMuted,
                    maxLines = 1
                )
            }
            Text(
                text = persona.roleLabel,
                style = MaterialTheme.typography.bodySmall,
                color = if (selected) TextSecondary else TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
