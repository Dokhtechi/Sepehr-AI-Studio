package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.domain.model.AppLanguage
import com.example.domain.model.AppThemeMode
import com.example.ui.i18n.LocalStudioStrings
import com.example.ui.i18n.StudioStrings

private val AiStudioDarkColorScheme = darkColorScheme(
    primary = StudioBluePrimary,
    onPrimary = Color(0xFF061630),
    primaryContainer = StudioBlueContainer,
    onPrimaryContainer = StudioOnBlueContainer,
    secondary = StudioCyanSecondary,
    onSecondary = Color(0xFF05202E),
    secondaryContainer = StudioCyanContainer,
    onSecondaryContainer = StudioOnCyanContainer,
    tertiary = StudioVioletTertiary,
    onTertiary = Color(0xFF1F1240),
    tertiaryContainer = StudioVioletContainer,
    onTertiaryContainer = StudioOnVioletContainer,
    background = StudioDarkBackground,
    onBackground = StudioDarkOnSurface,
    surface = StudioDarkSurface,
    onSurface = StudioDarkOnSurface,
    surfaceVariant = StudioDarkSurfaceContainer,
    onSurfaceVariant = StudioDarkOnSurfaceVariant,
    surfaceContainerLow = StudioDarkSurface,
    surfaceContainer = StudioDarkSurfaceContainer,
    surfaceContainerHigh = StudioDarkSurfaceHigh,
    outline = StudioDarkOutline,
    outlineVariant = StudioDarkOutlineVariant,
    error = StudioErrorDark,
    onError = Color(0xFF3D060D),
    errorContainer = StudioErrorContainerDark,
    onErrorContainer = Color(0xFFFFDADF)
)

private val AiStudioLightColorScheme = lightColorScheme(
    primary = StudioBluePrimaryLight,
    onPrimary = Color.White,
    primaryContainer = StudioBlueContainerLight,
    onPrimaryContainer = StudioOnBlueContainerLight,
    secondary = StudioCyanSecondaryLight,
    onSecondary = Color.White,
    secondaryContainer = StudioCyanContainerLight,
    onSecondaryContainer = StudioOnCyanContainerLight,
    tertiary = StudioVioletTertiaryLight,
    onTertiary = Color.White,
    tertiaryContainer = StudioVioletContainerLight,
    onTertiaryContainer = StudioOnVioletContainerLight,
    background = StudioLightBackground,
    onBackground = StudioLightOnSurface,
    surface = StudioLightSurface,
    onSurface = StudioLightOnSurface,
    surfaceVariant = StudioLightSurfaceContainer,
    onSurfaceVariant = StudioLightOnSurfaceVariant,
    surfaceContainerLow = StudioLightSurface,
    surfaceContainer = StudioLightSurfaceContainer,
    surfaceContainerHigh = StudioLightSurfaceHigh,
    outline = StudioLightOutline,
    outlineVariant = StudioLightOutlineVariant,
    error = StudioErrorLight,
    onError = Color.White,
    errorContainer = StudioErrorContainerLight,
    onErrorContainer = Color(0xFF5A0A14)
)

private val AiStudioShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun AiStudioMobileTheme(
    themeMode: AppThemeMode = AppThemeMode.DARK,
    appLanguage: AppLanguage = AppLanguage.PERSIAN,
    content: @Composable (isDark: Boolean) -> Unit
) {
    val isDark = when (themeMode) {
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val isPersian = appLanguage == AppLanguage.PERSIAN
    val layoutDirection = if (isPersian) LayoutDirection.Rtl else LayoutDirection.Ltr
    val strings = if (isPersian) StudioStrings.Persian else StudioStrings.English

    CompositionLocalProvider(
        LocalLayoutDirection provides layoutDirection,
        LocalStudioStrings provides strings
    ) {
        MaterialTheme(
            colorScheme = if (isDark) AiStudioDarkColorScheme else AiStudioLightColorScheme,
            typography = buildIdeTypography(isPersian),
            shapes = AiStudioShapes
        ) {
            content(isDark)
        }
    }
}
