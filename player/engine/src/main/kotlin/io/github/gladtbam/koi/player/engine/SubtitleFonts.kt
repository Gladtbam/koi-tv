package io.github.gladtbam.koi.player.engine

import android.content.Context
import android.system.Os
import android.util.Log
import io.github.gladtbam.koi.core.fonts.BundledFonts
import io.github.gladtbam.koi.core.fonts.CjkVariant
import io.github.gladtbam.koi.core.fonts.FontDirs
import java.io.File
import java.io.IOException

/**
 * libass 通过 fontconfig 找字体。随 libass 一起编译的 fontconfig 用的是桌面 Linux 的默认路径，
 * 在 Android 上找不到配置文件，也写不了缓存，所以这里生成一份配置。
 *
 * 字幕指定的字体找不到时（片源没带、系统里也没有），先按字体名判断风格：名字里有"宋""明朝""Mincho""Times"
 * 之类的用衬线字体 Noto Serif CJK（多数系统自带），等宽字体用系统的等宽字体，其余（黑体、圆体、艺术字等）
 * 用随应用打包的 Noto Sans CJK，各设备显示一致。libass 每次找不到字体时都会问 fontconfig 有哪些替代，
 * 所以样式里的字体和 \fn 指定的字体一样处理；片源或系统里有原字体时不替代。
 *
 * fontconfig 只能按路径读字体，读不了安装包里的文件，所以先把内置字体复制到缓存目录：存储不足时系统可以清掉，
 * 下次播放前再复制。系统里自带的 Noto Sans CJK 版本各不相同，不用。
 *
 * libass 只在创建渲染器时读一次配置，同一次播放里所有 ASS 字幕共用这个渲染器，
 * 所以字形按创建播放器时选中的字幕定，播放中换字幕不变。
 *
 * 用户导入的字体（[FontDirs.imported]）和当前服务器的后备字体（[FontDirs.fallback]）也在 fontconfig 的字体文件夹里，
 * 字幕指定的字体正好在这里面时就用原字体，不用替代。
 */
internal object SubtitleFonts {

    private const val TAG = "SubtitleFonts"
    private const val ENV_FONTCONFIG_FILE = "FONTCONFIG_FILE"

    /** 在安装包里不压缩存放，才能直接拿到长度。 */
    private const val BUNDLED_FONT_ASSET = BundledFonts.NOTO_SANS_CJK_ASSET

    /** 系统字体目录。Android 10 起有些设备把一部分字体放在 /product/fonts。 */
    private val SYSTEM_FONT_DIRS = listOf("/system/fonts", "/product/fonts")

    /** 和内置字体重复的系统字体。 */
    private const val SYSTEM_DUPLICATE_FONTS = "NotoSansCJK*"

    /**
     * 内置字体复制失败时（比如存储满了）用系统字体，Droid Sans Fallback 是没有 Noto CJK 的精简系统里的中文字体。
     */
    private val SYSTEM_FALLBACK_FAMILIES = listOf("Droid Sans Fallback", "Roboto")

    /**
     * 字体名里有这些词就当作衬线字体（宋体、明朝体、楷体和西文衬线字体）。按子串比较，不区分大小写。
     * 名字里有 "Sans" 的不算（比如 Microsoft Sans Serif）。
     */
    val SERIF_KEYWORDS = listOf(
        // 中文：宋体、仿宋、明体（细明体等）、楷体、隶书
        "宋", "明體", "明体", "楷", "隶", "隸", "Song", "SimSun", "Ming", "Kai", "LiSu",
        // 日文：明朝体（ＭＳ 明朝、游明朝、リュウミン等）
        "明朝", "Mincho", "Ryumin", "リュウミン",
        // 韩文：바탕、명조、궁서
        "바탕", "명조", "궁서", "Batang", "Myeongjo", "Gungsuh",
        // 西文衬线字体
        "Times", "Georgia", "Cambria", "Garamond", "Palatino", "Antiqua", "Baskerville", "Bodoni", "Didot",
        "Constantia", "Bookman", "Caslon", "Minion",
    )

    /** 字体名里有这些词就当作等宽字体。不用 "Sans Mono"，它会匹配到替代用的 Droid Sans Mono。 */
    val MONOSPACE_KEYWORDS = listOf(
        "monospace", "Courier", "Consolas", "Lucida Console", "Monaco", "Menlo", "Inconsolata", "Typewriter",
        "DejaVu Sans Mono", "Liberation Mono", "Noto Sans Mono", "Source Code",
    )

    /** Android 系统自带的等宽字体，只有西文；中日韩文字再从 sans-serif 的备用字体里找。 */
    private val MONOSPACE_FAMILIES = listOf("Droid Sans Mono", "Cutive Mono")

    /** 系统自带的西文衬线字体，排在 Noto Serif CJK 后面，没有衬线 CJK 字体的系统上至少西文是衬线的。 */
    private const val LATIN_SERIF_FAMILY = "Noto Serif"

    private const val COPY_BUFFER_BYTES = 256 * 1024

    private var environmentSet = false

    /** 先把内置字体复制好。第一次要复制约 19 MB，应用启动时在后台线程调用，免得卡住第一次播放。 */
    fun prepare(context: Context) = synchronized(this) {
        copyBundledFont(context, File(context.cacheDir, "fonts"))
    }

    /**
     * 每次创建播放器前调用，libass 创建渲染器时才读配置。字幕指定的字体找不到时用 [variant] 的字形。
     * [fallbackFontDir] 是当前服务器的后备字体文件夹，没有时为 null。
     */
    fun ensureConfigured(context: Context, variant: CjkVariant, fallbackFontDir: File? = null) = synchronized(this) {
        try {
            val bundledDir = File(context.cacheDir, "fonts")
            val hasBundledFont = copyBundledFont(context, bundledDir)
            val text = buildConfig(
                fontDirs = listOfNotNull(bundledDir.path.takeIf { hasBundledFont }) +
                    SYSTEM_FONT_DIRS + FontDirs.imported(context).path + listOfNotNull(fallbackFontDir?.path),
                cacheDir = File(context.cacheDir, "fontconfig").apply { mkdirs() }.path,
                fallbackFamilies = fallbackFamilies(variant),
                rejectGlobs = if (hasBundledFont) SYSTEM_FONT_DIRS.map { "$it/$SYSTEM_DUPLICATE_FONTS" } else emptyList(),
                serifFamilies = serifFamilies(variant),
                monospaceFamilies = MONOSPACE_FAMILIES,
            )
            val config = File(context.noBackupFilesDir, "fonts.conf")
            if (!config.exists() || config.readText() != text) config.writeText(text)
            // 环境变量只设一次：libass 的线程可能正在读它
            if (!environmentSet) {
                Os.setenv(ENV_FONTCONFIG_FILE, config.path, true)
                environmentSet = true
            }
        } catch (e: Exception) {
            // 配置不上时 libass 仍然能用字幕和片源自带的字体
            Log.w(TAG, "fontconfig 配置失败", e)
        }
    }

    /** 选中的字形排第一。内置字体每种字形都包含全部中日韩文字，后面几种基本用不上。 */
    fun fallbackFamilies(variant: CjkVariant): List<String> =
        variantOrder(variant).map { it.familyName } + SYSTEM_FALLBACK_FAMILIES

    /**
     * 衬线字体用系统自带的 Noto Serif CJK，family 名的后缀和 Sans 版一样。
     * 旧系统的 Noto Serif CJK 没有香港字形，这时按 [variantOrder] 用繁体。
     */
    fun serifFamilies(variant: CjkVariant): List<String> =
        variantOrder(variant).map { "Noto Serif CJK ${it.name}" } + LATIN_SERIF_FAMILY

    /**
     * 首选的字形没有时，接着用最接近的：港繁和台繁互为备用，再是简体，日文、韩文的汉字写法差得更远。
     */
    fun variantOrder(variant: CjkVariant): List<CjkVariant> = when (variant) {
        CjkVariant.SC -> listOf(CjkVariant.SC, CjkVariant.TC, CjkVariant.HK, CjkVariant.JP, CjkVariant.KR)
        CjkVariant.TC -> listOf(CjkVariant.TC, CjkVariant.HK, CjkVariant.SC, CjkVariant.JP, CjkVariant.KR)
        CjkVariant.HK -> listOf(CjkVariant.HK, CjkVariant.TC, CjkVariant.SC, CjkVariant.JP, CjkVariant.KR)
        CjkVariant.JP -> listOf(CjkVariant.JP, CjkVariant.TC, CjkVariant.HK, CjkVariant.SC, CjkVariant.KR)
        CjkVariant.KR -> listOf(CjkVariant.KR, CjkVariant.TC, CjkVariant.HK, CjkVariant.JP, CjkVariant.SC)
    }

    /** 复制失败时返回 false，改用系统字体。 */
    private fun copyBundledFont(context: Context, dir: File): Boolean {
        val target = File(dir, BUNDLED_FONT_ASSET.substringAfterLast('/'))
        val temp = File(dir, target.name + ".tmp")
        return try {
            val expectedLength = context.assets.openFd(BUNDLED_FONT_ASSET).use { it.length }
            if (target.length() == expectedLength) return true
            dir.mkdirs()
            // 先写临时文件再改名，复制到一半被打断也不会留下不完整的字体
            context.assets.open(BUNDLED_FONT_ASSET).use { input ->
                temp.outputStream().use { input.copyTo(it, COPY_BUFFER_BYTES) }
            }
            temp.length() == expectedLength && temp.renameTo(target)
        } catch (e: IOException) {
            Log.w(TAG, "内置字体复制失败", e)
            false
        } finally {
            temp.delete()
        }
    }

    fun buildConfig(
        fontDirs: List<String>,
        cacheDir: String,
        fallbackFamilies: List<String>,
        rejectGlobs: List<String> = emptyList(),
        serifFamilies: List<String> = emptyList(),
        monospaceFamilies: List<String> = emptyList(),
    ): String = buildString {
        appendLine("""<?xml version="1.0"?>""")
        appendLine("""<!DOCTYPE fontconfig SYSTEM "urn:fontconfig:fonts.dtd">""")
        appendLine("<fontconfig>")
        fontDirs.forEach { appendLine("  <dir>${it.escapeXml()}</dir>") }
        appendLine("  <cachedir>${cacheDir.escapeXml()}</cachedir>")
        if (rejectGlobs.isNotEmpty()) {
            appendLine("  <selectfont>")
            appendLine("    <rejectfont>")
            rejectGlobs.forEach { appendLine("      <glob>${it.escapeXml()}</glob>") }
            appendLine("    </rejectfont>")
            appendLine("  </selectfont>")
        }
        appendLine("  <alias>")
        appendLine("    <family>sans-serif</family>")
        appendLine("    <prefer>")
        fallbackFamilies.forEach { appendLine("      <family>${it.escapeXml()}</family>") }
        appendLine("    </prefer>")
        appendLine("  </alias>")
        if (serifFamilies.isNotEmpty()) {
            // 先处理名字里直接写了 serif 的，后面按关键词的规则就不会再匹配到这里加上的 Noto Serif CJK
            (listOf("serif") + SERIF_KEYWORDS).forEach { appendSubstitution(it, serifFamilies, exclude = "sans") }
        }
        if (monospaceFamilies.isNotEmpty()) {
            MONOSPACE_KEYWORDS.forEach { appendSubstitution(it, monospaceFamilies, exclude = null) }
        }
        appendLine("</fontconfig>")
    }

    /**
     * 字体名包含 [keyword]（且不包含 [exclude]）时，在它后面加上 [families]。libass 按顺序找，
     * 原字体在就用原字体，不在就用第一个找得到的替代字体，都找不到时才用 sans-serif。
     */
    private fun StringBuilder.appendSubstitution(keyword: String, families: List<String>, exclude: String?) {
        appendLine("  <match target=\"pattern\">")
        appendLine("    <test qual=\"any\" name=\"family\" compare=\"contains\"><string>${keyword.escapeXml()}</string></test>")
        if (exclude != null) {
            appendLine("    <test qual=\"all\" name=\"family\" compare=\"not_contains\"><string>${exclude.escapeXml()}</string></test>")
        }
        appendLine("    <edit name=\"family\" mode=\"append\">")
        families.forEach { appendLine("      <string>${it.escapeXml()}</string>") }
        appendLine("    </edit>")
        appendLine("  </match>")
    }

    private fun String.escapeXml(): String =
        replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
