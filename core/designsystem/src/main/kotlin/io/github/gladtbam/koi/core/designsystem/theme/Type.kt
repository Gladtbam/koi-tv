package io.github.gladtbam.koi.core.designsystem.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Typography

/**
 * 字号阶梯：32 / 24 / 20 / 18 / 16 / 14 sp，最小 14 sp。
 *
 * 只打算内置常规字重的字体，层级主要靠字号和颜色区分，只有标题用粗体。
 */
internal val KoiTypography = Typography(
    // 详情页大标题
    headlineLarge = TextStyle(fontSize = 32.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold),
    // 页面标题
    headlineMedium = TextStyle(fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold),
    headlineSmall = TextStyle(fontSize = 24.sp, lineHeight = 32.sp),
    // 行标题、卡片标题
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 28.sp),
    titleMedium = TextStyle(fontSize = 18.sp, lineHeight = 26.sp),
    titleSmall = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    // 正文、简介
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    // 元数据、标签：电视上不再往下
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    labelLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    labelMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    labelSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
)
