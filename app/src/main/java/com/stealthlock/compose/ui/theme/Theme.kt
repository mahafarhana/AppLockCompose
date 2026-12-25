package com.stealthlock.compose.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object ObsidianColors {
    val Background = Color(0xFF090B10)
    val Stage = Color(0xFF0D1017)
    val SurfaceContainer = Color(0xFF131722)
    val SurfaceContainerHigh = Color(0xFF1B202E)
    val OutlineVariant = Color(0xFF262C3D)
    val PrimaryCobalt = Color(0xFF5B8DEF)
    val VerifiedEmerald = Color(0xFF10B981)
    val WarningAmber = Color(0xFFF59E0B)
    val ErrorCrimson = Color(0xFFEF4444)
    val OnSurface = Color(0xFFF1F5F9)
    val OnSurfaceVariant = Color(0xFF94A3B8)
}

private val ObsidianColorScheme = darkColorScheme(
    primary = ObsidianColors.PrimaryCobalt,
    onPrimary = Color.White,
    secondary = ObsidianColors.SurfaceContainerHigh,
    onSecondary = ObsidianColors.OnSurface,
    tertiary = ObsidianColors.VerifiedEmerald,
    background = ObsidianColors.Background,
    onBackground = ObsidianColors.OnSurface,
    surface = ObsidianColors.Stage,
    onSurface = ObsidianColors.OnSurface,
    surfaceVariant = ObsidianColors.SurfaceContainer,
    onSurfaceVariant = ObsidianColors.OnSurfaceVariant,
    outlineVariant = ObsidianColors.OutlineVariant,
    error = ObsidianColors.ErrorCrimson,
    onError = Color.White
)

@Composable
fun StealthLockTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ObsidianColorScheme,
        content = content
    )
}
