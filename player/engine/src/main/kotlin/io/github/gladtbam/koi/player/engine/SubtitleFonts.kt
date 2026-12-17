package io.github.gladtbam.koi.player.engine

import android.content.Context
import android.system.Os
import android.util.Log
import io.github.gladtbam.koi.core.fonts.BundledFonts
import io.github.gladtbam.koi.core.fonts.CjkVariant
import java.io.File
import java.io.IOException

/**
 * libass 通过 fontconfig 找字体。随 libass 一起编译的 fontconfig 用的是桌面 Linux 的默认路径，
 * 在 Android 上找不到配置文件，也写不了缓存，所以这里生成一份配置。
 *
 * 字幕指定的字体找不到时，用随应用打包的 Noto Sans CJK，各设备显示一致。fontconfig 只能按路径读字体，
 * 读不了安装包里的文件，所以先把它复制到缓存目录：存储不足时系统可以清掉，下次播放前再复制。
 * 系统里自带的 Noto Sans CJK 版本各不相同，不用。
 *
 * libass 只在创建渲染器时读一次配置，同一次播放里所有 ASS 字幕共用这个渲染器，
 * 所以字形按创建播放器时选中的字幕定，播放中换字幕不变。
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

    private const val COPY_BUFFER_BYTES = 256 * 1024

    private var environmentSet = false

    /** 先把内置字体复制好。第一次要复制约 19 MB，应用启动时在后台线程调用，免得卡住第一次播放。 */
    fun prepare(context: Context) = synchronized(this) {
        copyBundledFont(context, File(context.cacheDir, "fonts"))
    }

    /** 每次创建播放器前调用，libass 创建渲染器时才读配置。字幕指定的字体找不到时用 [variant] 的字形。 */
    fun ensureConfigured(context: Context, variant: CjkVariant) = synchronized(this) {
        try {
            val bundledDir = File(context.cacheDir, "fonts")
            val hasBundledFont = copyBundledFont(context, bundledDir)
            // 用户以后导入的字体放在这里
            val userFontDir = File(context.filesDir, "fonts")
            val text = buildConfig(
                fontDirs = listOfNotNull(bundledDir.path.takeIf { hasBundledFont }) +
                    SYSTEM_FONT_DIRS + userFontDir.path,
                cacheDir = File(context.cacheDir, "fontconfig").apply { mkdirs() }.path,
                fallbackFamilies = fallbackFamilies(variant),
                rejectGlobs = if (hasBundledFont) SYSTEM_FONT_DIRS.map { "$it/$SYSTEM_DUPLICATE_FONTS" } else emptyList(),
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

    /** 选中的字形排第一。每种字形都包含全部中日韩文字，后面几种基本用不上。 */
    fun fallbackFamilies(variant: CjkVariant): List<String> =
        (listOf(variant) + CjkVariant.entries.filter { it != variant }).map { it.familyName } + SYSTEM_FALLBACK_FAMILIES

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
        appendLine("</fontconfig>")
    }

    private fun String.escapeXml(): String =
        replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
