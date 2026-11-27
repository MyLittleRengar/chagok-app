package com.project.autoledger

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val BrandGradient = Brush.linearGradient(
    listOf(Color(0xFF6366F1), Color(0xFF8B5CF6), Color(0xFFD946EF))
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF6366F1), onPrimary = Color.White,
    background = Color(0xFFF6F7FB), onBackground = Color(0xFF171717),
    surface = Color.White, onSurface = Color(0xFF171717),
    surfaceVariant = Color(0xFFEEF0F6), onSurfaceVariant = Color(0xFF6B7280),
    outline = Color(0xFFD4D4D8), outlineVariant = Color(0xFFE8EAF0),
    secondaryContainer = Color(0xFFE0E7FF), onSecondaryContainer = Color(0xFF3730A3),
    error = Color(0xFFEF4444)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF818CF8), onPrimary = Color(0xFF1E1B4B),
    background = Color(0xFF0A0A0A), onBackground = Color(0xFFEDEDED),
    surface = Color(0xFF171717), onSurface = Color(0xFFEDEDED),
    surfaceVariant = Color(0xFF262626), onSurfaceVariant = Color(0xFFA3A3A3),
    outline = Color(0xFF404040), outlineVariant = Color(0xFF2A2A2A),
    secondaryContainer = Color(0xFF312E81), onSecondaryContainer = Color(0xFFE0E7FF),
    error = Color(0xFFF87171)
)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        content = content
    )
}

@Composable
fun AppLogo(logoSize: Dp) {
    Canvas(Modifier.size(logoSize)) {
        val s = size.width / 512f
        drawRoundRect(
            brush = Brush.linearGradient(
                listOf(Color(0xFF6366F1), Color(0xFFA855F7)),
                start = Offset.Zero,
                end = Offset(size.width, size.height)
            ),
            cornerRadius = CornerRadius(120f * s)
        )
        fun bar(x: Float, y: Float, w: Float, alpha: Float) = drawRoundRect(
            color = Color.White.copy(alpha = alpha),
            topLeft = Offset(x * s, y * s),
            size = Size(w * s, 64f * s),
            cornerRadius = CornerRadius(32f * s)
        )
        bar(96f, 308f, 320f, 0.45f)
        bar(126f, 224f, 260f, 0.72f)
        bar(156f, 140f, 200f, 1f)
    }
}

@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(0.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(Modifier.padding(16.dp), content = content)
    }
}

@Composable
fun CategoryBadge(emoji: String, color: Color, badgeSize: Dp = 44.dp) {
    Box(
        Modifier.size(badgeSize).clip(RoundedCornerShape(14.dp)).background(color.copy(alpha = 0.3f)),
        contentAlignment = Alignment.Center
    ) {
        Text(emoji, fontSize = (badgeSize.value * 0.45f).sp)
    }
}

@Composable
fun AppProgress(
    value: Long,
    max: Long,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary
) {
    val ratio = if (max > 0) value.toFloat() / max else 0f
    val fill = when {
        ratio > 1f -> Color(0xFFEF4444)
        ratio >= 0.8f -> Color(0xFFF59E0B)
        else -> color
    }
    Box(
        modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Box(
            Modifier.fillMaxHeight().fillMaxWidth(ratio.coerceIn(0f, 1f))
                .clip(RoundedCornerShape(50)).background(fill)
        )
    }
}

@Composable
fun GradientButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Box(
        modifier.height(52.dp).clip(RoundedCornerShape(16.dp))
            .background(BrandGradient, alpha = if (enabled) 1f else 0.5f)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
    }
}