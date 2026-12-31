package com.dunakachetan.nani.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object NaniColors {
    val BgDark = Color(0xFF12131A)
    val Surface = Color(0xFF1A1C26)
    val Surface2 = Color(0xFF232634)
    val Primary = Color(0xFF5B8DEF)
    val Cyan = Color(0xFF38BDF8)
    val Violet = Color(0xFFA78BFA)
    val Success = Color(0xFF34D399)
    val Danger = Color(0xFFF87171)
    val Amber = Color(0xFFFBBF24)
    val TextPrimary = Color(0xFFF3F5FA)
    val TextMuted = Color(0xFF9AA3B8)
    val Border = Color(0xFF2F3447)
}

private val NaniDarkScheme = darkColorScheme(
    primary = NaniColors.Primary,
    onPrimary = Color(0xFF0E1118),
    secondary = NaniColors.Cyan,
    tertiary = NaniColors.Violet,
    background = NaniColors.BgDark,
    onBackground = NaniColors.TextPrimary,
    surface = NaniColors.Surface,
    onSurface = NaniColors.TextPrimary,
    surfaceVariant = NaniColors.Surface2,
    onSurfaceVariant = NaniColors.TextMuted,
    error = NaniColors.Danger,
    outline = NaniColors.Border,
)

@Composable
fun NaniTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = NaniDarkScheme,
        content = content,
    )
}
