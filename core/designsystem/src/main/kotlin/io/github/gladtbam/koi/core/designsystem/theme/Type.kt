package io.github.gladtbam.koi.core.designsystem.theme

import android.content.Context
import android.graphics.Typeface
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.AndroidFont
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontLoadingStrategy
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Typography
import io.github.gladtbam.koi.core.fonts.BundledFonts

private object NotoSansCjkLoader : AndroidFont.TypefaceLoader {
    override fun loadBlocking(context: Context, font: AndroidFont): Typeface = BundledFonts.notoSansCjk(context)

    override suspend fun awaitLoad(context: Context, font: AndroidFont): Typeface = loadBlocking(context, font)
}

/** 内置的 Noto Sans CJK 只有常规字重，标题的粗体由 Compose 合成。 */
private object NotoSansCjkFont : AndroidFont(
    loadingStrategy = FontLoadingStrategy.Blocking,
    typefaceLoader = NotoSansCjkLoader,
    variationSettings = FontVariation.Settings(),
) {
    override val weight: FontWeight = FontWeight.Normal
    override val style: FontStyle = FontStyle.Normal
}

/** 界面文字都用内置字体，不随电视厂商的系统字体变化。 */
internal val KoiFontFamily: FontFamily = FontFamily(NotoSansCjkFont)

private val Base = TextStyle(fontFamily = KoiFontFamily)

/**
 * 字号阶梯：32 / 24 / 20 / 18 / 16 / 14 sp，最小 14 sp。
 *
 * 内置字体只有常规字重，层级主要靠字号和颜色区分，只有标题用粗体。
 */
internal val KoiTypography = Typography(
    // 详情页大标题
    headlineLarge = Base.copy(fontSize = 32.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold),
    // 页面标题
    headlineMedium = Base.copy(fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold),
    headlineSmall = Base.copy(fontSize = 24.sp, lineHeight = 32.sp),
    // 行标题、卡片标题
    titleLarge = Base.copy(fontSize = 20.sp, lineHeight = 28.sp),
    titleMedium = Base.copy(fontSize = 18.sp, lineHeight = 26.sp),
    titleSmall = Base.copy(fontSize = 16.sp, lineHeight = 24.sp),
    // 正文、简介
    bodyLarge = Base.copy(fontSize = 16.sp, lineHeight = 24.sp),
    // 元数据、标签：电视上不再往下
    bodyMedium = Base.copy(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = Base.copy(fontSize = 14.sp, lineHeight = 20.sp),
    labelLarge = Base.copy(fontSize = 16.sp, lineHeight = 24.sp),
    labelMedium = Base.copy(fontSize = 14.sp, lineHeight = 20.sp),
    labelSmall = Base.copy(fontSize = 14.sp, lineHeight = 20.sp),
)
