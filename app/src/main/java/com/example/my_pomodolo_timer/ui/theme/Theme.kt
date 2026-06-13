package com.example.my_pomodolo_timer.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

// 常時表示前提のダーク固定テーマ(ライト/動的カラーは使わない)
// primary=作業(青/Cool)、secondary=休憩(暖色/Warm)。リング色はstepTypeで切り替える
private val DarkColorScheme = darkColorScheme(
    primary = CoolAccent,
    onPrimary = OnCoolAccent,
    secondary = WarmAccent,
    onSecondary = OnWarmAccent,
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
