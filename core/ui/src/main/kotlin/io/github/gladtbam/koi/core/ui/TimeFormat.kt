package io.github.gladtbam.koi.core.ui

import android.content.Context
import android.text.format.DateFormat
import java.text.SimpleDateFormat

/**
 * 几点几分，按系统设置用 12 或 24 小时制，按 [context] 的语言写（设置里可以选和系统不同的界面语言）。
 *
 * 系统的 [DateFormat.getTimeFormat] 在旧系统上按系统语言写上午、下午，会出现“AM7:08”。
 */
fun clockFormat(context: Context): SimpleDateFormat {
    val locale = context.resources.configuration.locales[0]
    val skeleton = if (DateFormat.is24HourFormat(context)) "Hm" else "hm"
    return SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, skeleton), locale)
}
