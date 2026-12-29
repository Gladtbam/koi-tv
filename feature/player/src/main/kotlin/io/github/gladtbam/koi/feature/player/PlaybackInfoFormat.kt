package io.github.gladtbam.koi.feature.player

import kotlin.math.abs
import kotlin.math.roundToInt

/** 播放信息里的一行：左边说明，右边内容。[label] 为空时接着上一行。 */
internal data class InfoRow(val label: String, val value: String)

internal data class InfoSection(val title: String, val rows: List<InfoRow>)

/** 播放信息和诊断报告的写法。 */
internal object PlaybackInfoFormat {

    /** 5.1、7.1 这样常见的声道数写成声道布局；单声道、立体声和其他数目由调用的地方按语言写。 */
    fun channelLayout(channels: Int): String? = when (channels) {
        6 -> "5.1"
        8 -> "7.1"
        else -> null
    }

    /** 调高或调低几分贝，比如“+3.2 dB”“−4.0 dB”。 */
    fun decibels(db: Float): String {
        val tenths = (db * 10).roundToInt()
        val sign = if (tenths > 0) {
            "+"
        } else if (tenths < 0) {
            "\u2212"
        } else {
            ""
        }
        return "$sign${abs(tenths) / 10}.${abs(tenths) % 10} dB"
    }

    /**
     * 诊断报告的纯文本：标题、[header] 里的几行，再按节列出 [sections]。
     * 说明为空的行是上一行的接续，缩进写在下面。[separator] 隔开说明和内容，按界面语言给，比如“：”或“: ”。
     */
    fun report(title: String, header: List<InfoRow>, sections: List<InfoSection>, separator: String): String =
        buildString {
            appendLine(title)
            header.forEach { appendRow(it, separator) }
            sections.forEach { section ->
                appendLine()
                appendLine("[${section.title}]")
                section.rows.forEach { appendRow(it, separator) }
            }
        }

    private fun StringBuilder.appendRow(row: InfoRow, separator: String) {
        if (row.label.isEmpty()) appendLine("  ${row.value}") else appendLine("${row.label}$separator${row.value}")
    }
}
