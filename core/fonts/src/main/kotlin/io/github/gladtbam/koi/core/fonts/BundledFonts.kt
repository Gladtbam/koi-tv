package io.github.gladtbam.koi.core.fonts

import android.content.Context
import android.graphics.Typeface
import java.util.Locale

/**
 * 随应用打包的字体：Noto Sans CJK 常规体（notofonts/noto-cjk Sans2.004，SIL OFL 1.1），
 * 界面、SRT 字幕和 libass 的默认字体都用它，各设备显示一致。
 */
object BundledFonts {

    /** 安装包里不压缩存放，系统可以直接映射。 */
    const val NOTO_SANS_CJK_ASSET = "fonts/NotoSansCJK-Regular.ttc"

    // 字体文件里各地区字形的顺序
    private const val FACE_JP = 0
    private const val FACE_KR = 1
    private const val FACE_SC = 2
    private const val FACE_TC = 3
    private const val FACE_HK = 4

    @Volatile
    private var cached: Pair<Int, Typeface>? = null

    /**
     * 按系统语言选简繁日韩字形。系统直接映射安装包里的字体文件，不复制，也不全部读进内存。
     * 读不出来时用系统的无衬线字体。只有常规字重，要粗体时由系统合成。
     */
    fun notoSansCjk(context: Context): Typeface {
        val face = cjkFaceIndex(context.resources.configuration.locales[0])
        cached?.let { (index, typeface) -> if (index == face) return typeface }
        return Typeface.Builder(context.assets, NOTO_SANS_CJK_ASSET)
            .setTtcIndex(face)
            .setFallback("sans-serif")
            .build()
            .also { cached = face to it }
    }

    /** 不是中日韩语言时用简体字形。 */
    internal fun cjkFaceIndex(locale: Locale): Int = when (locale.language) {
        "ja" -> FACE_JP
        "ko" -> FACE_KR
        "zh" -> when {
            locale.country == "HK" -> FACE_HK
            locale.script == "Hant" || locale.country == "TW" || locale.country == "MO" -> FACE_TC
            else -> FACE_SC
        }
        else -> FACE_SC
    }
}
