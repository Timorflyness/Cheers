package com.lihuan.bili.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.lihuan.bili.data.Settings
import com.itos.coui.theme.CouiColorScheme
import com.itos.coui.theme.CouiTheme
import com.itos.coui.theme.CouiTypography

val Pink = Color(0xFFFB7299)
val PinkDeep = Color(0xFFE4557C)
val Blue = Color(0xFF3C9DFF)

val LocalAppDark = staticCompositionLocalOf { false }
val LocalGlassOn = staticCompositionLocalOf { true }

object AppColors {
    val accent: Color @Composable get() = CouiTheme.colorScheme.accent
    val page: Color @Composable get() = CouiTheme.colorScheme.background
    val card: Color @Composable get() = CouiTheme.colorScheme.card
    val primary: Color @Composable get() = CouiTheme.colorScheme.onSurface
    val secondary: Color @Composable get() = CouiTheme.colorScheme.onSurfaceVariant
    val divider: Color @Composable get() = CouiTheme.colorScheme.outlineVariant
    val isDark: Boolean @Composable get() = CouiTheme.isDark

    /** 视频封面下的压暗遮罩色 */
    val scrim: Color get() = Color(0x66000000)

}

private fun lightScheme(accent: Color) = CouiColorScheme(
    accent = accent,
    onAccent = Color.White,
    surface = Color.White,
    container = Color.White,
    onSurface = Color(0xE6000000),
    onSurfaceVariant = Color(0x8A000000),
    outlineVariant = Color(0x14000000),
    background = Color(0xFFF2F3F5),
    card = Color.White,
    menuSurface = Color.White,
)

private fun darkScheme(accent: Color) = CouiColorScheme(
    accent = accent,
    onAccent = Color.White,
    surface = Color(0xFF121212),
    container = Color(0xFF1C1C1E),
    onSurface = Color(0xE6FFFFFF),
    onSurfaceVariant = Color(0x8AFFFFFF),
    outlineVariant = Color(0x1FFFFFFF),
    background = Color.Black,
    card = Color(0xFF1C1C1E),
    menuSurface = Color(0xFF1C1C1E),
)

private val appTypography = CouiTypography(
    body = TextStyle(
        fontFamily = FontFamily.Default,
        fontSize = 15.sp,
        fontWeight = FontWeight.Normal,
        lineHeight = 24.sp,
    ),
    label = TextStyle(
        fontFamily = FontFamily.Default,
        fontSize = 12.sp,
        fontWeight = FontWeight.Normal,
        lineHeight = 16.sp,
    ),
    menuItem = TextStyle(
        fontFamily = FontFamily.Default,
        fontSize = 14.sp,
        fontWeight = FontWeight.Medium,
        lineHeight = 20.sp,
    ),
)

@Composable
fun resolveDark(): Boolean = when (Settings.darkMode) {
    1 -> false
    2 -> true
    else -> isSystemInDarkTheme()
}

@Composable
fun CoCoBiliTheme(
    dark: Boolean = resolveDark(),
    content: @Composable () -> Unit,
) {
    // 主题色：默认 B 站粉，设置里选了别的色就走那一套；
    // 进了某条视频时由 CoverTint 临时接管成封面主色，退出播放页自动让回
    val accent = CoverTint.color
        ?: if (Settings.accentColor != 0) Color(Settings.accentColor) else Pink
    CouiTheme(
        darkTheme = dark,
        colorScheme = if (dark) darkScheme(accent) else lightScheme(accent),
        typography = appTypography,
    ) {
        CompositionLocalProvider(
            LocalAppDark provides dark,
            LocalGlassOn provides (Settings.glass && !com.lihuan.bili.data.GlassTier.weak),
            content = content,
        )
    }
}

/** 统一的文字样式，避免各处重复构造。 */
object AppText {
    /**
     * 全局字重：设置里的「字体粗细」倍率乘到原字重上。
     * 500 是标准中等，乘 1.4 能到 700（粗体），乘 0.8 落到 400（常规偏细）。
     */
    fun weight(base: FontWeight): FontWeight {
        val scale = com.lihuan.bili.data.Settings.fontWeight
        if (scale == 1f) return base
        // 系统字体多数只有 regular / medium / bold 三档，单纯按倍率乘经常落在档位之间，
        // 看起来就像没变。这里按「偏离 100% 的程度」加/减字重，再对齐到 100 一档，
        // 保证 120% 起能看到 SemiBold、135% 起是 Bold。
        val delta = (scale - 1f) * 800f
        val raw = base.weight + delta
        val step = (kotlin.math.round(raw / 100f) * 100).toInt().coerceIn(100, 900)
        return FontWeight(step)
    }

    fun title(size: Float = 15f): TextStyle = TextStyle(
        fontFamily = FontFamily.Default,
        fontSize = size.sp,
        fontWeight = weight(FontWeight.Medium),
        lineHeight = (size * 1.4f).sp,
        letterSpacing = 0.1.sp,
    )

    // 正文默认用 Medium：以前默认 Normal，标题是 SemiBold，两块看着差两档；
    // 设置里把字重调大时正文也总是比标题细一截（评论「太细快看不见」就是这么来的）
    fun normal(size: Float = 13f, weight: FontWeight = FontWeight.Medium): TextStyle = TextStyle(
        fontFamily = FontFamily.Default,
        fontSize = size.sp,
        fontWeight = AppText.weight(weight),
        lineHeight = (size * 1.4f).sp,
    )

    fun numbers(size: Float = 12f): TextStyle = TextStyle(
        fontFamily = FontFamily.Default,
        fontSize = size.sp,
        fontWeight = weight(FontWeight.Normal),
        lineHeight = (size * 1.3f).sp,
    )
}
