package com.henry.budgetmvp.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat

val LocalBudgetIsDark = staticCompositionLocalOf { false }

/**
 * Shared properties for every ModalBottomSheet so the phone's top status bar icons
 * stay white over our Midnight Navy header & dark modal scrim in both Light and Dark themes,
 * while bottom navigation bar icons match the active theme.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun budgetModalBottomSheetProperties(): ModalBottomSheetProperties {
    val isDark = LocalBudgetIsDark.current
    return remember(isDark) {
        ModalBottomSheetProperties(
            isAppearanceLightStatusBars = false,
            isAppearanceLightNavigationBars = !isDark
        )
    }
}

/**
 * Keeps status bar icons white on custom Compose Dialogs (e.g., date pickers & alerts)
 * whose separate Android Dialog window would otherwise fall back to light-theme dark icons.
 */
@Composable
fun KeepWhiteStatusBarIcons() {
    val isDark = LocalBudgetIsDark.current
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val targetWindow = (view.parent as? DialogWindowProvider)?.window
                ?: (view.context as? Activity)?.window
            targetWindow?.let { win ->
                val controller = WindowCompat.getInsetsController(win, view)
                controller.isAppearanceLightStatusBars = false
                controller.isAppearanceLightNavigationBars = !isDark
            }
        }
    }
}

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

    CompositionLocalProvider(LocalBudgetIsDark provides isDark) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}
