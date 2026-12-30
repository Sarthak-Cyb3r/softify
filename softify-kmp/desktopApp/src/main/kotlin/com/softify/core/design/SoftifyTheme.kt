package com.softify.core.design

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf

val LocalAppTokens = staticCompositionLocalOf { AppTokens.ClassicAmoled }

@Composable
fun SoftifyTheme(
    auroraGlass: Boolean = false,
    content: @Composable () -> Unit,
) {
    val tokens = if (auroraGlass) AppTokens.AuroraGlass else AppTokens.ClassicAmoled
    val scheme = darkColorScheme(
        primary = tokens.accent,
        secondary = tokens.accentViolet,
        tertiary = tokens.accentCyan,
        background = tokens.background,
        surface = tokens.surface,
        surfaceVariant = tokens.surfaceElevated,
        onBackground = tokens.textPrimary,
        onSurface = tokens.textPrimary,
        onSurfaceVariant = tokens.textSecondary,
        error = tokens.error,
        outline = tokens.divider,
    )
    CompositionLocalProvider(LocalAppTokens provides tokens) {
        MaterialTheme(
            colorScheme = scheme,
            content = content,
        )
    }
}

object SoftifyTokens {
    val current: AppTokens
        @Composable get() = LocalAppTokens.current
}
