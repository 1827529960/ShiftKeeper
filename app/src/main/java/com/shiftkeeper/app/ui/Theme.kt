package com.shiftkeeper.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Color(0xFF0B5FA5),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD6E3F7),
    onPrimaryContainer = Color(0xFF001C38),
    secondary = Color(0xFF565E71),
    onSecondary = Color.White,
    background = Color(0xFFF7F9FC),
    onBackground = Color(0xFF191C20),
    surface = Color.White,
    onSurface = Color(0xFF191C20),
    surfaceVariant = Color(0xFFE0E2EC),
    onSurfaceVariant = Color(0xFF44474F),
    error = Color(0xFFBA1A1A)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFA3C9FF),
    onPrimary = Color(0xFF00315C),
    primaryContainer = Color(0xFF004781),
    onPrimaryContainer = Color(0xFFD6E3F7),
    secondary = Color(0xFFBEC6DC),
    onSecondary = Color(0xFF283141),
    background = Color(0xFF111418),
    onBackground = Color(0xFFE2E2E6),
    surface = Color(0xFF191C20),
    onSurface = Color(0xFFE2E2E6),
    surfaceVariant = Color(0xFF44474F),
    onSurfaceVariant = Color(0xFFC4C6D0),
    error = Color(0xFFFFB4AB)
)

/**
 * 班次配色。
 *
 * **全应用唯一的配色定义处**——日历、首页、周期编辑器都从这里取色，
 * 改颜色只需改这里一处。
 *
 * 六个班次对应六个索引：
 * 0 白班、1 中班、2 前夜、3 后夜、4 检修、5 休息
 */
object ShiftPalette {
    val Day = Color(0xFF1E88E5)        // 白班：蓝
    val Mid = Color(0xFF00897B)        // 中班：青绿
    val Night = Color(0xFF5E35B1)       // 前夜：紫
    val Night2 = Color(0xFF7E57C2)      // 后夜：淡紫
    val Maintenance = Color(0xFF00838F) // 检修：青
    val Rest = Color(0xFF78909C)        // 休息：灰

    /** 按 colorIndex 取色 */
    fun of(index: Int): Color = when (index) {
        0 -> Day
        1 -> Mid
        2 -> Night
        3 -> Night2
        4 -> Maintenance
        5 -> Rest
        else -> Day
    }

    /** 按班次类型取色（用于没有 colorIndex 的场景） */
    fun of(kind: com.shiftkeeper.app.core.ShiftKind): Color = when (kind) {
        com.shiftkeeper.app.core.ShiftKind.DAY -> Day
        com.shiftkeeper.app.core.ShiftKind.NIGHT -> Night
        com.shiftkeeper.app.core.ShiftKind.MAINTENANCE -> Maintenance
        com.shiftkeeper.app.core.ShiftKind.REST -> Rest
    }
}

@Composable
fun ShiftKeeperTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content
    )
}
