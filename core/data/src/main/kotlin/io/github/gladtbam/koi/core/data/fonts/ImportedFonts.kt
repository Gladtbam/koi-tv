package io.github.gladtbam.koi.core.data.fonts

import android.content.Context
import android.os.storage.StorageManager
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.gladtbam.koi.core.fonts.FontDirs
import io.github.gladtbam.koi.core.fonts.FontFace
import io.github.gladtbam.koi.core.fonts.FontFileInfo
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 一个字体文件。[faces] 是里面各个字形的名字，字体集（TTC）有好几个。 */
data class LocalFont(val fileName: String, val sizeBytes: Long, val faces: List<FontFace>)

/** 导入不了的原因。 */
enum class FontRejection {
    /** 不是字体文件，或者压缩包里没有字体。 */
    NOT_A_FONT,

    /** 网页用的 WOFF/WOFF2，字幕渲染读不了。 */
    UNSUPPORTED_FORMAT,

    /** 单个字体超过 [ImportedFonts.MAX_FONT_BYTES]。 */
    TOO_LARGE,

    /** 设备存储空间不够。 */
    NO_SPACE,

    /** 读写出错。 */
    FAILED,
}

data class RejectedFont(val name: String, val reason: FontRejection)

data class FontImportReport(val imported: List<LocalFont>, val rejected: List<RejectedFont>) {
    operator fun plus(other: FontImportReport) = FontImportReport(imported + other.imported, rejected + other.rejected)
}

/**
 * 用户导入的字幕字体。放在 [FontDirs.imported]，libass 创建播放器时会扫描这个文件夹，按字体名找到它们。
 *
 * 接受 TrueType、OpenType 和 TTC/OTC 字体集，也接受字幕组发的 zip 字体包（只取里面的字体文件）。
 * 文件先写到临时文件夹，确认是字体后再改名放进去。
 */
@Singleton
class ImportedFonts internal constructor(
    private val dir: File,
    private val staging: File,
    /** 还能写多少字节。 */
    private val freeBytes: (File) -> Long = File::getUsableSpace,
    private val maxZipBytes: Long = MAX_ZIP_BYTES,
) {

    @Inject
    constructor(@ApplicationContext context: Context) : this(
        FontDirs.imported(context),
        FontDirs.staging(FontDirs.imported(context)),
        allocatableBytes(context),
    )

    init {
        // 导入的字体和字体包共用这个文件夹
        FontDirs.clearStaleStaging(staging)
    }

    private val _fonts = MutableStateFlow<List<LocalFont>?>(null)

    /** 已导入的字体，按字体名排序；还没读过文件夹时为 null。 */
    val fonts: StateFlow<List<LocalFont>?> = _fonts.asStateFlow()

    /** 重新读文件夹。只读文件头和名字表，很快，但仍要在后台线程调用。 */
    fun refresh() = synchronized(this) {
        _fonts.value = listFonts(dir)
    }

    /**
     * 导入一个上传的文件：字体文件、zip 字体包，或者看文件头像字体的文件。[fileName] 是上传时的文件名。
     * 在后台线程调用；[file] 由调用方删除。
     */
    fun import(fileName: String, file: File): FontImportReport = synchronized(this) {
        val name = baseName(fileName)
        val report = when (val extension = name.substringAfterLast('.', "").lowercase()) {
            "zip" -> importZip(name, file)
            in WEB_FONT_EXTENSIONS -> rejected(name, FontRejection.UNSUPPORTED_FORMAT)
            else -> {
                // 没有扩展名或扩展名不对时，按文件头判断
                val looksLikeFont =
                    extension in FONT_EXTENSIONS || readHeader(file)?.let(FontFileInfo::isFontHeader) == true
                if (looksLikeFont) {
                    file.inputStream().use { importOne(name, it, file.length()) }
                } else {
                    rejected(name, FontRejection.NOT_A_FONT)
                }
            }
        }
        _fonts.value = listFonts(dir)
        report
    }

    /** 删掉一个导入的字体。下次创建播放器时生效。 */
    fun delete(fileName: String): Boolean = synchronized(this) {
        val file = File(dir, baseName(fileName))
        val deleted = file.parentFile == dir && file.delete()
        _fonts.value = listFonts(dir)
        deleted
    }

    /** 删掉所有导入的字体。 */
    fun clear() = synchronized(this) {
        dir.listFiles().orEmpty().forEach { it.delete() }
        _fonts.value = listFonts(dir)
    }

    private fun importZip(name: String, file: File): FontImportReport = try {
        importZip(name, file, Charsets.UTF_8)
    } catch (_: IllegalArgumentException) {
        // 中文系统上打的包，文件名常常是 GBK 编码，按 UTF-8 读会出错
        try {
            importZip(name, file, Charset.forName("GBK"))
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "压缩包读不了：$name", e)
            rejected(name, FontRejection.FAILED)
        }
    } catch (e: IOException) {
        Log.w(TAG, "压缩包读不了：$name", e)
        rejected(name, FontRejection.FAILED)
    }.let { if (it.imported.isEmpty() && it.rejected.isEmpty()) rejected(name, FontRejection.NOT_A_FONT) else it }

    private fun importZip(packName: String, file: File, charset: Charset): FontImportReport {
        var report = FontImportReport(emptyList(), emptyList())
        var entries = 0
        ZipInputStream(file.inputStream().buffered(), charset).use { zip ->
            val unzipped = CountingInputStream(zip)
            val skipped = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val entry = zip.nextEntry ?: break
                if (++entries > MAX_ZIP_ENTRIES) break
                importEntry(entry, unzipped)?.let { report += it }
                // 没读完的、不是字体的也自己解完：留给 nextEntry 去跳过的话，解了多少就数不到了
                while (unzipped.bytes <= maxZipBytes && unzipped.read(skipped) >= 0) Unit
                if (unzipped.bytes > maxZipBytes) return report + rejected(packName, FontRejection.TOO_LARGE)
            }
        }
        return report
    }

    /** 压缩包里的一项。不是字体时返回 null。 */
    private fun importEntry(entry: ZipEntry, input: InputStream): FontImportReport? {
        if (entry.isDirectory) return null
        val path = entry.name.replace('\\', '/')
        val name = path.substringAfterLast('/')
        // macOS 打包时附带的资源文件
        if (path.startsWith("__MACOSX/") || name.startsWith(".")) return null
        return when (name.substringAfterLast('.', "").lowercase()) {
            in FONT_EXTENSIONS -> importOne(name, input, entry.size)
            in WEB_FONT_EXTENSIONS -> rejected(name, FontRejection.UNSUPPORTED_FORMAT)
            // 说明文字、图片之类，不算导入失败
            else -> null
        }
    }

    /** [knownSize] 不知道时为 -1。不关闭 [input]。 */
    private fun importOne(name: String, input: InputStream, knownSize: Long): FontImportReport {
        if (knownSize > MAX_FONT_BYTES) return rejected(name, FontRejection.TOO_LARGE)
        staging.mkdirs()
        dir.mkdirs()
        if (freeBytes(staging) < RESERVED_SPACE_BYTES + knownSize.coerceAtLeast(0)) {
            return rejected(name, FontRejection.NO_SPACE)
        }
        val temp = File.createTempFile("import", ".tmp", staging)
        try {
            val copied = temp.outputStream().use { output -> copyAtMost(input, output, MAX_FONT_BYTES + 1) }
            if (copied > MAX_FONT_BYTES) return rejected(name, FontRejection.TOO_LARGE)
            val info = FontFileInfo.read(temp) ?: return rejected(
                name,
                if (readHeader(temp) in WEB_FONT_HEADERS) {
                    FontRejection.UNSUPPORTED_FORMAT
                } else {
                    FontRejection.NOT_A_FONT
                },
            )
            val target = targetFor(safeFileName(name), info)
            // 改名会直接替换原来那一份；先删旧的的话，改名失败时旧的也没了
            if (!temp.renameTo(target)) return rejected(name, FontRejection.FAILED)
            return FontImportReport(listOf(LocalFont(target.name, target.length(), info.faces)), emptyList())
        } catch (e: IOException) {
            Log.w(TAG, "导入失败：$name", e)
            return rejected(
                name,
                if (freeBytes(staging) < RESERVED_SPACE_BYTES) FontRejection.NO_SPACE else FontRejection.FAILED,
            )
        } finally {
            temp.delete()
        }
    }

    /** 存成什么文件：里面的字体和已有的那一份一样时替换它，只是文件名相同时换个名字，两个都留着。 */
    private fun targetFor(fileName: String, info: FontFileInfo): File {
        val extension = fileName.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }
        val stem = fileName.removeSuffix(extension)
        return generateSequence(1) { it + 1 }
            .map { File(dir, if (it == 1) fileName else "$stem ($it)$extension") }
            .first { !it.exists() || FontFileInfo.read(it)?.faces == info.faces }
    }

    /** 数从压缩包里解出了多少字节。 */
    private class CountingInputStream(input: InputStream) : FilterInputStream(input) {
        var bytes = 0L
            private set

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            super.read(buffer, offset, length).also { if (it > 0) bytes += it }
    }

    private fun rejected(name: String, reason: FontRejection) =
        FontImportReport(emptyList(), listOf(RejectedFont(name, reason)))

    companion object {
        private const val TAG = "ImportedFonts"

        /** 单个字体的上限。常见的中文字体在 10–30 MB。 */
        const val MAX_FONT_BYTES = 64L * 1024 * 1024

        /** 导入、从服务器同步后至少还要留这么多空间给系统和缓存。 */
        internal const val RESERVED_SPACE_BYTES = 200L * 1024 * 1024

        /** 防止损坏或恶意的压缩包。 */
        private const val MAX_ZIP_ENTRIES = 2_000

        /** 一个压缩包里的字体解出来最多这么多，免得很小的坏文件解出几十 GB，写很久还伤闪存。 */
        private const val MAX_ZIP_BYTES = 2L * 1024 * 1024 * 1024

        internal val FONT_EXTENSIONS = setOf("ttf", "otf", "ttc", "otc")
        internal val WEB_FONT_EXTENSIONS = setOf("woff", "woff2")

        /** wOFF、wOF2。 */
        private val WEB_FONT_HEADERS = setOf(0x774F4646, 0x774F4632)

        /** 文件夹里的字体，读不出名字的（比如别处放进来的坏文件）不列出。 */
        internal fun listFonts(dir: File): List<LocalFont> = dir.listFiles().orEmpty()
            .filter { it.isFile && !it.name.startsWith(".") }
            .mapNotNull { file -> FontFileInfo.read(file)?.let { LocalFont(file.name, file.length(), it.faces) } }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.faces.first().family })

        /** 算上系统需要时可以清掉的缓存，比 [File.getUsableSpace] 准。读不了时退回 [File.getUsableSpace]。 */
        internal fun allocatableBytes(context: Context): (File) -> Long {
            val storage = context.getSystemService(StorageManager::class.java)
            return { file ->
                try {
                    storage.getAllocatableBytes(storage.getUuidForPath(file))
                } catch (_: IOException) {
                    file.usableSpace
                }
            }
        }

        /** 去掉路径，有的浏览器上传时带着完整路径。 */
        internal fun baseName(fileName: String): String = fileName.substringAfterLast('/').substringAfterLast('\\')

        /** 存成文件时的名字：去掉文件系统不允许的字符，不以点开头，不太长。 */
        internal fun safeFileName(name: String): String {
            val cleaned =
                baseName(name).map { if (it.code < 0x20 || it in "/\\:*?\"<>|") '_' else it }.joinToString("").trim()
            val extension = cleaned.substringAfterLast('.', "").take(8)
            val stem = cleaned.removeSuffix(".$extension").take(MAX_NAME_CHARS)
            val safe = if (extension.isEmpty()) stem else "$stem.$extension"
            return when {
                safe.isEmpty() || safe.startsWith(".") -> "_$safe"
                else -> safe
            }
        }

        private const val MAX_NAME_CHARS = 120

        private fun readHeader(file: File): Int? = try {
            file.inputStream().use { input ->
                val bytes = ByteArray(4)
                if (input.readNBytesCompat(bytes) < 4) {
                    null
                } else {
                    ((bytes[0].toInt() and 0xFF) shl 24) or ((bytes[1].toInt() and 0xFF) shl 16) or
                        ((bytes[2].toInt() and 0xFF) shl 8) or (bytes[3].toInt() and 0xFF)
                }
            }
        } catch (_: IOException) {
            null
        }

        private fun InputStream.readNBytesCompat(buffer: ByteArray): Int {
            var total = 0
            while (total < buffer.size) {
                val read = read(buffer, total, buffer.size - total)
                if (read < 0) break
                total += read
            }
            return total
        }

        /** 最多复制 [limit] 字节，返回复制了多少；超过上限时返回值大于等于 [limit]。 */
        internal fun copyAtMost(input: InputStream, output: OutputStream, limit: Long): Long {
            val buffer = ByteArray(64 * 1024)
            var total = 0L
            while (total < limit) {
                val read = input.read(buffer, 0, minOf(buffer.size.toLong(), limit - total).toInt())
                if (read < 0) break
                output.write(buffer, 0, read)
                total += read
            }
            return total
        }
    }
}
