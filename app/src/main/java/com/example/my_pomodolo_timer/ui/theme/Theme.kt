package com.example.my_pomodolo_timer.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

// 常時表示前提のダーク固定テーマ(ライト/動的カラーは使わない)
private val DarkColorScheme = darkColorScheme(
    primary = WorkAccent,
    onPrimary = OnWorkAccent,
    secondary = BreakAccent,
    onSecondary = OnBreakAccent,
    background = DarkBackground,
    onBackground = TextPrimary,
    surface = DarkSurface,
    onSurface = TextPrimary,
    surfaceVariant = RingTrack,
    onSurfaceVariant = TextSecondary,
    outline = OutlineGrey,
)

@Composable
fun MypomodolotimerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColorScheme,
        typography = Typography,
        content = content,
    )
}
