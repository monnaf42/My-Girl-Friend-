package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.CompanionPersona
import com.example.ui.theme.MidnightBg
import com.example.ui.theme.SuccessSoft

@Composable
fun PersonaAvatar(
    persona: CompanionPersona,
    size: Dp = 44.dp,
    showOnlineDot: Boolean = false,
    ringWidth: Dp = 2.dp,
    modifier: Modifier = Modifier
) {
    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(persona.avatarRes)
    } else {
        null
    }

    Box(modifier = modifier.size(size)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        colors = listOf(persona.accentStart, persona.accentEnd)
                    )
                )
                .padding(ringWidth)
                .clip(CircleShape)
                .background(MidnightBg)
        ) {
            AsyncImage(
                model = persona.avatarRes,
                contentDescription = "${persona.displayName} avatar",
                placeholder = previewPainter,
                error = previewPainter,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
            )
        }

        if (showOnlineDot) {
            val dotSize = (size * 0.25f).coerceIn(8.dp, 14.dp)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = (-1).dp, y = (-1).dp)
                    .size(dotSize)
                    .clip(CircleShape)
                    .background(SuccessSoft)
                    .border(1.5.dp, MidnightBg, CircleShape)
            )
        }
    }
}
