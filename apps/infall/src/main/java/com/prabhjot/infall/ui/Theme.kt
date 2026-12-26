@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.prabhjot.infall.ui

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color

val Ember = Color(0xFFFFB870)
val Deep = Color(0xE60B0D12)

/** Always dark, whatever the phone is set to: the controls float over open space. */
@Composable
fun InfallTheme(content: @Composable () -> Unit) = MaterialExpressiveTheme(
    colorScheme = darkColorScheme(
        primary = Ember, onPrimary = Color(0xFF3A1E00), primaryContainer = Color(0xFF55330C), onPrimaryContainer = Color(0xFFFFDDBB),
        secondary = Color(0xFFB9C8E8), onSecondary = Color(0xFF1D2A41), secondaryContainer = Color(0xFF2A3346), onSecondaryContainer = Color(0xFFDCE6FF),
        tertiary = Color(0xFF9AD4DC), onTertiary = Color(0xFF00363C), tertiaryContainer = Color(0xFF123F45), onTertiaryContainer = Color(0xFFC0F2F8),
        background = Color.Black, onBackground = Color(0xFFF1ECE6), surface = Color(0xFF0B0D12), onSurface = Color(0xFFF1ECE6),
        surfaceVariant = Color(0xFF232833), onSurfaceVariant = Color(0xFFC3C7D1), outline = Color(0xFF5B6270), outlineVariant = Color(0xFF333945),
    ),
    motionScheme = MotionScheme.expressive(),
    content = { CompositionLocalProvider(LocalContentColor provides Color(0xFFF1ECE6), content = content) },
)
