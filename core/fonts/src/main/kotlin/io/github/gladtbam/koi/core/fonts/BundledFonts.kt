package io.github.gladtbam.koi.core.fonts

import android.content.Context
import android.content.res.Resources
import android.graphics.Typeface
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** Noto Sans CJK 里的地区字形。每种字形都包含全部中日韩文字，只是同一个字的写法按各地标准不同。 */
enum class CjkVariant(internal val faceIndex: Int, val familyName: String) {
    JP(0, "Noto Sans CJK JP"),
    KR(1, "Noto Sans CJK KR"),
    SC(2, "Noto Sans CJK SC"),
    TC(3, "Noto Sans CJK TC"),
    HK(4, "Noto Sans CJK HK"),
}

/**
 * 随应用打包的字体：Noto Sans CJK 常规体（notofonts/noto-cjk Sans2.004，SIL OFL 1.1），
 * 界面、SRT 字幕和 libass 的默认字体都用它，各设备显示一致。
 */
object BundledFonts {

    /** 安装包里不压缩存放，系统可以直接映射。 */
    const val NOTO_SANS_CJK_ASSET = "fonts/NotoSansCJK-Regular.ttc"

    private val typefaces = ConcurrentHashMap<CjkVariant, Typeface>()

    /**
     * 界面和不知道语言的字幕用的字形，见 [defaultVariant]。界面语言就是进程的默认语言，
     * 设置里选了界面语言时 Activity 创建前会改掉它。
     */
    fun defaultVariant(): CjkVariant =
        defaultVariant(Locale.getDefault(), Resources.getSystem().configuration.locales[0])

    /**
     * 界面语言是中日韩语言时按界面语言选；不是时（比如英文界面）按系统语言，
     * 这样日文系统上把 Koi 改成英文，和跟随系统时一样用日本字形。都不是时用简体字形。
     */
    fun defaultVariant(appLocale: Locale, systemLocale: Locale): CjkVariant =
        cjkVariantOrNull(appLocale) ?: variantFor(systemLocale)

    /**
     * 系统直接映射安装包里的字体文件，不复制，也不全部读进内存。
     * 读不出来时用系统的无衬线字体。只有常规字重，要粗体时由系统合成。
     */
    fun notoSansCjk(context: Context, variant: CjkVariant = defaultVariant()): Typeface =
        typefaces.getOrPut(variant) {
            Typeface.Builder(context.assets, NOTO_SANS_CJK_ASSET)
                .setTtcIndex(variant.faceIndex)
                .setFallback("sans-serif")
                .build()
        }

    /** 不是中日韩语言时用简体字形。 */
    fun variantFor(locale: Locale): CjkVariant = cjkVariantOrNull(locale) ?: CjkVariant.SC

    private fun cjkVariantOrNull(locale: Locale): CjkVariant? = when (locale.language) {
        "ja" -> CjkVariant.JP
        "ko" -> CjkVariant.KR
        "zh" -> when {
            locale.country == "HK" -> CjkVariant.HK
            locale.script == "Hant" || locale.country == "TW" || locale.country == "MO" -> CjkVariant.TC
            else -> CjkVariant.SC
        }
        else -> null
    }
}
