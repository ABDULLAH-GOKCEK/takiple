package com.yazili.cocuktakip.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val NavyPrimary = Color(0xFF1E3A8A)
val NavyDeep = Color(0xFF0F172A)
val TealSecondary = Color(0xFF0D9488)
val StudyPurple = Color(0xFF6366F1)
val AmberGold = Color(0xFFF59E0B)
val AlertRed = Color(0xFFEF4444)
val SoftBackground = Color(0xFFF8FAFC)
val CardSurface = Color(0xFFFFFFFF)
val BorderSubtle = Color(0xFFE2E8F0)
val MutedText = Color(0xFF475569)
val SafeGreen = Color(0xFF10B981)
val SafeGreenDark = Color(0xFF16A34A)

private val AppColorScheme = lightColorScheme(
    primary = NavyPrimary,
    onPrimary = Color.White,
    secondary = TealSecondary,
    onSecondary = Color.White,
    tertiary = AmberGold,
    background = SoftBackground,
    surface = CardSurface,
    onBackground = NavyDeep,
    onSurface = NavyDeep,
    outline = BorderSubtle,
    error = AlertRed
)

@Composable
fun KalkanRehberTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AppColorScheme,
        content = content
    )
}
