package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.AiCategory
import com.example.domain.model.AvailabilityStatus
import com.example.domain.model.Modality
import com.example.ui.i18n.LocalStudioStrings
import com.example.ui.theme.StatusAvailableAccent
import com.example.ui.theme.StatusBackendAccent
import com.example.ui.theme.StatusOnDeviceAccent
import com.example.ui.theme.StatusPreviewAccent

fun categoryIcon(category: AiCategory): ImageVector = when (category) {
    AiCategory.GEMINI -> Icons.Rounded.AutoAwesome
    AiCategory.LIVE -> Icons.Rounded.RecordVoiceOver
    AiCategory.IMAGES -> Icons.Rounded.Image
    AiCategory.VIDEO -> Icons.Rounded.Movie
    AiCategory.AUDIO -> Icons.Rounded.GraphicEq
    AiCategory.MUSIC -> Icons.Rounded.MusicNote
    AiCategory.AGENTS -> Icons.Rounded.Hub
    AiCategory.GEMMA -> Icons.Rounded.Memory
}

fun availabilityColor(status: AvailabilityStatus): Color = when (status) {
    AvailabilityStatus.AVAILABLE_NOW -> StatusAvailableAccent
    AvailabilityStatus.PREVIEW -> StatusPreviewAccent
    AvailabilityStatus.BACKEND_REQUIRED -> StatusBackendAccent
    AvailabilityStatus.ON_DEVICE_DOWNLOAD -> StatusOnDeviceAccent
}

fun formatContextTokens(tokens: Int): String = when {
    tokens <= 0 -> "—"
    tokens >= 1_000_000 -> "${tokens / 1_000_000}M"
    tokens >= 1_000 -> "${tokens / 1_000}K"
    else -> tokens.toString()
}

@Composable
fun AvailabilityBadge(
    status: AvailabilityStatus,
    modifier: Modifier = Modifier
) {
    val strings = LocalStudioStrings.current
    val accent = availabilityColor(status)
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = accent.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(accent)
            )
            Text(
                text = strings.availabilityLabel(status),
                style = MaterialTheme.typography.labelMedium,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun ModalityTag(
    modality: Modality,
    modifier: Modifier = Modifier
) {
    val strings = LocalStudioStrings.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Text(
            text = strings.modalityLabel(modality),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            maxLines = 1
        )
    }
}

@Composable
fun MetricPill(
    label: String,
    accent: Color = MaterialTheme.colorScheme.primary,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = accent.copy(alpha = 0.12f)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = accent,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            maxLines = 1
        )
    }
}

@Composable
fun CategoryHeaderChip(
    category: AiCategory,
    modifier: Modifier = Modifier
) {
    val strings = LocalStudioStrings.current
    val accent = com.example.ui.theme.categoryAccentColor(category)
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = accent.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.3f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = categoryIcon(category),
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = strings.categoryLabel(category),
                style = MaterialTheme.typography.labelMedium,
                color = accent,
                maxLines = 1
            )
        }
    }
}
