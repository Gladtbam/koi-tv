package io.github.gladtbam.koi.core.fonts

import android.content.Context
import java.io.File

/**
 * 字幕字体放在哪些文件夹。libass 每次创建播放器时让 fontconfig 扫描这些文件夹，按字体名找字体。
 *
 * 往文件夹里放字体时，先写到同一个分区上的 [staging] 再改名放进去：fontconfig 可能正在扫描，
 * 不能让它读到写了一半的文件。
 */
object FontDirs {

    /** 用户导入的字体。放在应用的数据目录，系统清理缓存时不会删掉。 */
    fun imported(context: Context): File = File(context.filesDir, "fonts")

    /** 下载的字体包（[FontPack]）。和导入的字体一样放在数据目录里，系统清理缓存时不会删掉。 */
    fun packs(context: Context): File = File(context.filesDir, "font-packs")

    /** 系统里有没有 Noto Serif CJK。很多盒子精简掉了，这时宋体要靠字体包。 */
    fun systemHasSerifCjk(): Boolean = SYSTEM_DIRS.any { dir ->
        File(dir).listFiles().orEmpty().any { it.name.startsWith("NotoSerifCJK", ignoreCase = true) }
    }

    /** 系统字体目录。Android 10 起有些设备把一部分字体放在 /product/fonts。 */
    val SYSTEM_DIRS = listOf("/system/fonts", "/product/fonts")

    /** 从服务器同步的后备字体，每台服务器一个文件夹。系统存储不足时可以清掉，下次再同步。 */
    fun fallback(context: Context, serverId: String): File = fallbackDir(fallbackRoot(context), serverId)

    /** [root] 是 [fallbackRoot]。 */
    fun fallbackDir(root: File, serverId: String): File = File(root, safeName(serverId))

    /** 所有服务器的后备字体文件夹都在这里面。 */
    fun fallbackRoot(context: Context): File = File(context.cacheDir, "fallback-fonts")

    /** 写了一半的文件放在这里，写完再改名放进 [dir]。要和 [dir] 在同一个分区上，改名才不用复制。 */
    fun staging(dir: File): File = File(dir.parentFile, ".staging")

    /**
     * 删掉 [staging] 里很久没动过的文件：导入或下载到一半时 Koi 被系统关掉，留下的文件没人删，
     * 一个可能有几十 MB。正在写的文件一直在变，不会被删。
     */
    fun clearStaleStaging(staging: File, nowMillis: Long = System.currentTimeMillis()) {
        staging.listFiles().orEmpty()
            .filter { it.isFile && nowMillis - it.lastModified() > STALE_STAGING_MS }
            .forEach { it.delete() }
    }

    private const val STALE_STAGING_MS = 60 * 60 * 1000L

    /** 文件夹名只留字母、数字和 `-_.`，服务器 ID 一般本来就是这样。 */
    internal fun safeName(name: String): String =
        name.map { if (it.isLetterOrDigit() || it in "-_.") it else '_' }.joinToString("").ifEmpty { "_" }
            .let { if (it == "." || it == "..") "_" else it }
}
