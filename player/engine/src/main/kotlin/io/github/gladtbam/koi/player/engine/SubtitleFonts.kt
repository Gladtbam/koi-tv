package io.github.gladtbam.koi.player.engine

import android.content.Context
import android.system.Os
import android.util.Log
import java.io.File

/**
 * libass 通过 fontconfig 找字体。随 libass 一起编译的 fontconfig 用的是桌面 Linux 的默认路径，
 * 在 Android 上找不到配置文件，也写不了缓存，每次播放都要重新扫一遍字体。
 *
 * 这里生成一份配置：读系统字体目录，缓存放在应用的缓存目录；字幕指定的字体找不到时，
 * 先用 Noto Sans CJK（中日韩文字都有，各家电视系统基本都带）。
 */
internal object SubtitleFonts {

    private const val TAG = "SubtitleFonts"
    private const val ENV_FONTCONFIG_FILE = "FONTCONFIG_FILE"

    /** 系统字体目录。Android 10 起有些设备把一部分字体放在 /product/fonts。 */
    private val SYSTEM_FONT_DIRS = listOf("/system/fonts", "/product/fonts")

    /**
     * 字幕指定的字体找不到时依次尝试。简体排在前面；按字幕语言选简繁日字形是之后的事。
     * Droid Sans Fallback 是没有 Noto CJK 的精简系统里的中文字体。
     */
    private val FALLBACK_FAMILIES = listOf(
        "Noto Sans CJK SC",
        "Noto Sans CJK TC",
        "Noto Sans CJK JP",
        "Noto Sans CJK KR",
        "Droid Sans Fallback",
        "Roboto",
    )

    @Volatile
    private var configured = false

    /** 要在 libass 创建渲染器之前调用，也就是创建播放器时。只在第一次调用时写文件。 */
    fun ensureConfigured(context: Context) {
        if (configured) return
        synchronized(this) {
            if (configured) return
            try {
                val cacheDir = File(context.cacheDir, "fontconfig").apply { mkdirs() }
                // 用户以后导入的字体放在这里
                val appFontDir = File(context.filesDir, "fonts")
                val config = File(context.noBackupFilesDir, "fonts.conf")
                val text = buildConfig(SYSTEM_FONT_DIRS + appFontDir.absolutePath, cacheDir.absolutePath, FALLBACK_FAMILIES)
                if (!config.exists() || config.readText() != text) config.writeText(text)
                Os.setenv(ENV_FONTCONFIG_FILE, config.absolutePath, true)
            } catch (e: Exception) {
                // 配置不上时 libass 仍然能用字幕和片源自带的字体，只是找不到系统字体
                Log.w(TAG, "fontconfig 配置失败", e)
            }
            configured = true
        }
    }

    fun buildConfig(fontDirs: List<String>, cacheDir: String, fallbackFamilies: List<String>): String = buildString {
        appendLine("""<?xml version="1.0"?>""")
        appendLine("""<!DOCTYPE fontconfig SYSTEM "urn:fontconfig:fonts.dtd">""")
        appendLine("<fontconfig>")
        fontDirs.forEach { appendLine("  <dir>${it.escapeXml()}</dir>") }
        appendLine("  <cachedir>${cacheDir.escapeXml()}</cachedir>")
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
