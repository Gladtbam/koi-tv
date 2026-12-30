package io.github.gladtbam.koi.player.engine

import io.github.peerless2012.ass.AssVideoColorSpace

/**
 * ASS 字幕的颜色按哪种色彩标准换算。
 *
 * 早年的字幕滤镜把字幕的颜色按标清的 BT.601 换成 YUV，再叠进视频里。片源是高清的 BT.709 时颜色会偏一点，
 * 字幕组看着偏了以后的颜色来配招牌和歌词，所以播放器要照样偏过去才对得上。换算由 libass-android 做，
 * 它按文件头的 `YCbCr Matrix` 和视频的色彩空间换，没写时当作 BT.601。
 *
 * 但它对别的片源也换，而那些片子的字幕没有这段历史：HDR 片上纯红会变成橙红。和 mpv 默认的做法一样，只在片源是
 * BT.709 时换，其他片源原样显示。
 */
internal object SubtitleColors {

    /**
     * 画字幕时告诉 libass-android 视频是什么色彩空间。片源不是 BT.709 时给字幕自己的 [subtitle]，两边一样就不会换；
     * 不知道字幕的时为 null。
     */
    fun videoSpace(video: AssVideoColorSpace, subtitle: AssVideoColorSpace?): AssVideoColorSpace =
        if (video == AssVideoColorSpace.BT709_TV) video else subtitle ?: AssVideoColorSpace.BT601_TV

    /**
     * 文件头里写的色彩空间。没写和认不出的，libass-android 都当作 BT.601。240M 和 FCC 它认得，但这里没有对应的，
     * 用最接近的：几乎没有这样的文件。
     */
    fun subtitleSpace(data: ByteArray, offset: Int = 0, length: Int = data.size): AssVideoColorSpace {
        val head = String(data, offset, minOf(length, HEAD_BYTES), Charsets.ISO_8859_1)
        return when (MATRIX.find(head)?.groupValues?.get(1)?.uppercase()) {
            "TV.709", "TV.240M" -> AssVideoColorSpace.BT709_TV
            "PC.709", "PC.240M" -> AssVideoColorSpace.BT709_PC
            "PC.601", "PC.FCC" -> AssVideoColorSpace.BT601_PC
            else -> AssVideoColorSpace.BT601_TV
        }
    }

    /** `[Script Info]` 在文件最前面，后面的字体、图片可能有几十 MB。 */
    private const val HEAD_BYTES = 16 * 1024
    private val MATRIX = Regex("""^YCbCr Matrix:[ \t]*(\S+)""", setOf(RegexOption.MULTILINE, RegexOption.IGNORE_CASE))
}
