package com.example.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

@Immutable
data class LishExtendedColors(
    val appBar: Color,
    val onAppBar: Color,
    val goldAccent: Color,
    val goldContainer: Color,
    val onGoldContainer: Color,
    val alertRed: Color,
    val alertRedContainer: Color,
    val onAlertRedContainer: Color,
    val softDivider: Color,
    val isDark: Boolean
)

private val LightLishExtendedColors = LishExtendedColors(
    appBar = LishCardLight,
    onAppBar = LishNavyInk,
    goldAccent = LishGoldAccent,
    goldContainer = LishGoldContainerLight,
    onGoldContainer = LishOnGoldContainerLight,
    alertRed = LishAlertRed,
    alertRedContainer = LishAlertContainerLight,
    onAlertRedContainer = LishOnAlertContainerLight,
    softDivider = LishOutlineVariantLight,
    isDark = false
)

private val DarkLishExtendedColors = LishExtendedColors(
    appBar = LishAppBarDark,
    onAppBar = LishOnSurfaceDark,
    goldAccent = LishGoldAccent,
    goldContainer = LishGoldContainerDark,
    onGoldContainer = LishOnGoldContainerDark,
    alertRed = LishAlertDark,
    alertRedContainer = LishAlertContainerDark,
    onAlertRedContainer = LishOnAlertContainerDark,
    softDivider = LishOutlineVariantDark,
    isDark = true
)

val LocalLishColors = staticCompositionLocalOf { LightLishExtendedColors }

private val DarkColorScheme = darkColorScheme(
    primary = LishPrimaryDark,
    onPrimary = LishOnPrimaryDark,
    primaryContainer = LishPrimaryContainerDark,
    onPrimaryContainer = LishOnPrimaryContainerDark,
    secondary = LishSecondaryDark,
    onSecondary = LishOnSecondaryDark,
    secondaryContainer = LishSecondaryContainerDark,
    onSecondaryContainer = LishOnSecondaryContainerDark,
    tertiary = LishGoldAccent,
    onTertiary = Color(0xFF261C00),
    tertiaryContainer = LishGoldContainerDark,
    onTertiaryContainer = LishOnGoldContainerDark,
    background = LishBackgroundDark,
    onBackground = LishOnSurfaceDark,
    surface = LishCardDark,
    onSurface = LishOnSurfaceDark,
    surfaceVariant = LishSurfaceVariantDark,
    onSurfaceVariant = LishOnSurfaceVariantDark,
    error = LishAlertDark,
    onError = Color(0xFF47000A),
    errorContainer = LishAlertContainerDark,
    onErrorContainer = LishOnAlertContainerDark,
    outline = LishOutlineDark,
    outlineVariant = LishOutlineVariantDark
)

private val LightColorScheme = lightColorScheme(
    primary = LishPrimaryBlue,
    onPrimary = Color.White,
    primaryContainer = LishPrimaryContainerLight,
    onPrimaryContainer = LishOnPrimaryContainerLight,
    secondary = SecondaryLight,
    onSecondary = Color.White,
    secondaryContainer = LishSecondaryContainerLight,
    onSecondaryContainer = LishOnSecondaryContainerLight,
    tertiary = LishGoldAccent,
    onTertiary = LishNavyInk,
    tertiaryContainer = LishGoldContainerLight,
    onTertiaryContainer = LishOnGoldContainerLight,
    background = LishBackgroundLight,
    onBackground = LishNavyInk,
    surface = LishCardLight,
    onSurface = LishNavyInk,
    surfaceVariant = LishSurfaceVariantLight,
    onSurfaceVariant = LishOnSurfaceVariantLight,
    error = LishAlertRed,
    onError = Color.White,
    errorContainer = LishAlertContainerLight,
    onErrorContainer = LishOnAlertContainerLight,
    outline = LishOutlineLight,
    outlineVariant = LishOutlineVariantLight
)

object LishThemeTokens {
    val colors: LishExtendedColors
        @Composable
        get() = LocalLishColors.current
}

@Composable
fun LishNilaiTheme(
    darkTheme: Boolean = false,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    MyApplicationTheme(darkTheme = darkTheme, dynamicColor = dynamicColor, content = content)
}

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = false,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }
    val extendedColors = if (darkTheme) DarkLishExtendedColors else LightLishExtendedColors

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = extendedColors.appBar.toArgb()
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !darkTheme
        }
    }

    CompositionLocalProvider(LocalLishColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}
