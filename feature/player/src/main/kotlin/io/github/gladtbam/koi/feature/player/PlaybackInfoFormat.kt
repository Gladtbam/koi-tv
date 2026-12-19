package io.github.gladtbam.koi.feature.player

import java.util.Locale

/** 播放信息里的一行：左边说明，右边内容。[label] 为空时接着上一行。 */
internal data class InfoRow(val label: String, val value: String)

internal data class InfoSection(val title: String, val rows: List<InfoRow>)

/** 播放信息里的数字格式，和语言无关的部分。 */
internal object PlaybackInfoFormat {

    /** 23.976025 写成 23.976，60.000004 写成 60。 */
    fun frameRate(value: Float): String =
        String.format(Locale.ROOT, "%.3f", value).trimEnd('0').trimEnd('.')

    /** 48000 写成 48 kHz，44100 写成 44.1 kHz。 */
    fun sampleRate(hz: Int): String = "${frameRate(hz / 1000f)} kHz"

    fun bitrate(bitsPerSecond: Long): String = bitrate(bitsPerSecond.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())

    fun bitrate(bitsPerSecond: Int): String = when {
        bitsPerSecond >= 1_000_000 -> String.format(Locale.ROOT, "%.1f Mbps", bitsPerSecond / 1_000_000.0)
        else -> "${bitsPerSecond / 1000} kbps"
    }

    fun size(bytes: Long): String = when {
        bytes >= GIB -> String.format(Locale.ROOT, "%.2f GB", bytes.toDouble() / GIB)
        bytes >= MIB -> String.format(Locale.ROOT, "%.1f MB", bytes.toDouble() / MIB)
        else -> "${bytes / 1024} KB"
    }

    /** 5.1、7.1 这样常见的声道数写成声道布局；单声道、立体声和其他数目由调用的地方按语言写。 */
    fun channelLayout(channels: Int): String? = when (channels) {
        6 -> "5.1"
        8 -> "7.1"
        else -> null
    }

    /**
     * 诊断报告的纯文本：标题、[header] 里的几行，再按节列出 [sections]。
     * 说明为空的行是上一行的接续，缩进写在下面。[separator] 隔开说明和内容，按界面语言给，比如“：”或“: ”。
     */
    fun report(title: String, header: List<InfoRow>, sections: List<InfoSection>, separator: String): String = buildString {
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

    private const val MIB = 1024L * 1024
    private const val GIB = 1024L * MIB
}
