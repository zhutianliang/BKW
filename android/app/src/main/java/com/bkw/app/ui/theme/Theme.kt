package com.bkw.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** 品牌蓝，取自图标底色。 */
val BkwBlue = Color(0xFF1A9CC0)

/** 安装中的提示色，独立于主题色，避免和品牌蓝混淆。 */
val BkwAmber = Color(0xFFE8B84B)

/** 磁盘占用圆环用色。 */
val BkwGreen = Color(0xFF6FCF97)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF4FC3E8),
    onPrimary = Color(0xFF00202B),
    primaryContainer = Color(0xFF0E4E63),
    onPrimaryContainer = Color(0xFFCDEFFF),
    secondary = Color(0xFF9ECBD9),
    onSecondary = Color(0xFF00363F),
    background = Color(0xFF0D0F12),
    onBackground = Color(0xFFE8EBEE),
    surface = Color(0xFF14171C),
    onSurface = Color(0xFFE8EBEE),
    surfaceVariant = Color(0xFF1C2027),
    onSurfaceVariant = Color(0xFF868D96),
    surfaceContainer = Color(0xFF14171C),
    surfaceContainerHigh = Color(0xFF1C2027),
    outline = Color(0xFF3A4048),
    outlineVariant = Color(0xFF262B33),
    error = Color(0xFFF2624F),
    onError = Color(0xFF2A0805),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF0E7C99),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFC6EAF5),
    onPrimaryContainer = Color(0xFF00343F),
    secondary = Color(0xFF3E7A8A),
    onSecondary = Color(0xFFFFFFFF),
    background = Color(0xFFF4F6F8),
    onBackground = Color(0xFF101418),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF101418),
    surfaceVariant = Color(0xFFE7ECF1),
    onSurfaceVariant = Color(0xFF5A646F),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFEAEFF3),
    outline = Color(0xFFAEB8C2),
    outlineVariant = Color(0xFFD6DDE4),
    error = Color(0xFFC63C2C),
    onError = Color(0xFFFFFFFF),
)

/** 深色是默认；传入 darkTheme=false 切到浅色。 */
@Composable
fun BkwTheme(darkTheme: Boolean = true, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}
