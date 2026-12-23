package com.example.ui.theme

import androidx.compose.ui.graphics.Color
import com.example.domain.model.AiCategory

// AI Studio Mobile — Obsidian Precision Dark Palette
val StudioDarkBackground = Color(0xFF0E1117)
val StudioDarkSurface = Color(0xFF151922)
val StudioDarkSurfaceContainer = Color(0xFF1C2230)
val StudioDarkSurfaceHigh = Color(0xFF242B3C)
val StudioDarkOutline = Color(0xFF313A4F)
val StudioDarkOutlineVariant = Color(0xFF252C3D)
val StudioDarkOnSurface = Color(0xFFE8ECF4)
val StudioDarkOnSurfaceVariant = Color(0xFF9AA5BD)

val StudioBluePrimary = Color(0xFF5A9BFF)
val StudioBlueContainer = Color(0xFF1A315A)
val StudioOnBlueContainer = Color(0xFFD6E6FF)

val StudioCyanSecondary = Color(0xFF38BDF8)
val StudioCyanContainer = Color(0xFF123647)
val StudioOnCyanContainer = Color(0xFFC8F0FF)

val StudioVioletTertiary = Color(0xFFA78BFA)
val StudioVioletContainer = Color(0xFF2F2352)
val StudioOnVioletContainer = Color(0xFFE7DEFF)

val StudioErrorDark = Color(0xFFF87171)
val StudioErrorContainerDark = Color(0xFF471B21)

// AI Studio Mobile — Crisp Studio Light Palette
val StudioLightBackground = Color(0xFFF3F6FB)
val StudioLightSurface = Color(0xFFFFFFFF)
val StudioLightSurfaceContainer = Color(0xFFE9EFF8)
val StudioLightSurfaceHigh = Color(0xFFDFE7F3)
val StudioLightOutline = Color(0xFFC3CCE0)
val StudioLightOutlineVariant = Color(0xFFDCE3F0)
val StudioLightOnSurface = Color(0xFF121722)
val StudioLightOnSurfaceVariant = Color(0xFF525E75)

val StudioBluePrimaryLight = Color(0xFF1F63E0)
val StudioBlueContainerLight = Color(0xFFDCE8FF)
val StudioOnBlueContainerLight = Color(0xFF0A265C)

val StudioCyanSecondaryLight = Color(0xFF0284C7)
val StudioCyanContainerLight = Color(0xFFD4F0FF)
val StudioOnCyanContainerLight = Color(0xFF06344F)

val StudioVioletTertiaryLight = Color(0xFF6D28D9)
val StudioVioletContainerLight = Color(0xFFECE3FF)
val StudioOnVioletContainerLight = Color(0xFF2D0A63)

val StudioErrorLight = Color(0xFFDC2626)
val StudioErrorContainerLight = Color(0xFFFFE0E2)

// Semantic status accents
val StatusAvailableAccent = Color(0xFF22C55E)
val StatusPreviewAccent = Color(0xFFF59E0B)
val StatusBackendAccent = Color(0xFF8B5CF6)
val StatusOnDeviceAccent = Color(0xFF06B6D4)

// Distinct category identity accents
fun categoryAccentColor(category: AiCategory): Color = when (category) {
    AiCategory.GEMINI -> Color(0xFF4C8DFF)
    AiCategory.LIVE -> Color(0xFF14B8A6)
    AiCategory.IMAGES -> Color(0xFFEC4899)
    AiCategory.VIDEO -> Color(0xFFF97316)
    AiCategory.AUDIO -> Color(0xFF22C55E)
    AiCategory.MUSIC -> Color(0xFFA855F7)
    AiCategory.AGENTS -> Color(0xFF38BDF8)
    AiCategory.GEMMA -> Color(0xFFEAB308)
}
