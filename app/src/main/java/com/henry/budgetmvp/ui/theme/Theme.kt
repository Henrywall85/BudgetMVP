package com.henry.budgetmvp.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark")
}

private val BudgetLightColorScheme = lightColorScheme(
    background = BudgetBackground,
    onBackground = BudgetOnSurface,
    surface = BudgetSurface,
    onSurface = BudgetOnSurface,
    primary = BudgetPrimary,
    onPrimary = BudgetOnPrimary,
    primaryContainer = BudgetPrimaryContainer,
    onPrimaryContainer = BudgetOnPrimaryContainer,
    secondary = BudgetSecondary,
    secondaryContainer = BudgetSecondaryContainer,
    onSecondaryContainer = BudgetOnSecondaryContainer,
    surfaceVariant = BudgetSurfaceVariant,
    onSurfaceVariant = BudgetOnSurfaceVariant,
    outline = BudgetOutline,
    outlineVariant = BudgetOutlineVariant,
    error = StatusDanger
)

private val BudgetDarkColorScheme = darkColorScheme(
    background = BudgetDarkBackground,
    onBackground = BudgetDarkOnSurface,
    surface = BudgetDarkSurface,
    onSurface = BudgetDarkOnSurface,
    primary = BudgetDarkPrimary,
    onPrimary = BudgetDarkOnPrimary,
    primaryContainer = BudgetDarkPrimaryContainer,
    onPrimaryContainer = BudgetDarkOnPrimaryContainer,
    secondary = BudgetDarkSecondary,
    secondaryContainer = BudgetDarkSecondaryContainer,
    onSecondaryContainer = BudgetDarkOnSecondaryContainer,
    surfaceVariant = BudgetDarkSurfaceVariant,
    onSurfaceVariant = BudgetDarkOnSurfaceVariant,
    outline = BudgetDarkOutline,
    outlineVariant = BudgetDarkOutlineVariant,
    error = Color(0xFFF87171)
)

@Composable
fun BudgetAppTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val colorScheme = if (isDark) BudgetDarkColorScheme else BudgetLightColorScheme

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            val controller = WindowCompat.getInsetsController(window, view)
            // All top screens use the Emerald header banner, so white status bar icons remain legible
            controller.isAppearanceLightStatusBars = false
            controller.isAppearanceLightNavigationBars = !isDark
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
