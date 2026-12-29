package io.github.gladtbam.koi.core.data.lan

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * 按顺序读 multipart/form-data 的各个部分，不把整个请求读进内存。浏览器上传文件就是这种格式：
 *
 * ```
 * --分隔符\r\n
 * Content-Disposition: form-data; name="fonts"; filename="a.ttf"\r\n
 * \r\n
 * 文件内容\r\n
 * --分隔符--\r\n
 * ```
 *
 * 用法：[nextPart] 读出一部分的头，再用 [copyBody] 读出内容，然后读下一部分。
 */
internal class MultipartReader(private val input: InputStream, boundary: String) {

    /** 内容后面的分隔符。在请求开头补一个换行，第一个分隔符也就和后面的一样了。 */
    private val delimiter = "\r\n--$boundary".toByteArray(Charsets.ISO_8859_1)
    private val buffer = ByteArray(maxOf(BUFFER_BYTES, delimiter.size * 2))
    private var start = 0
    private var end = 0
    private var eof = false
    private var finished = false

    /** 开头第一个分隔符之前的内容（一般没有）也当作要跳过的内容。 */
    private var inBody = true

    init {
        require(boundary.isNotEmpty() && boundary.length <= MAX_BOUNDARY_CHARS) { "分隔符不对" }
        buffer[0] = '\r'.code.toByte()
        buffer[1] = '\n'.code.toByte()
        end = 2
    }

    /** 下一部分的头（名字小写）；没有更多部分时返回 null。上一部分的内容没读完时跳过。 */
    fun nextPart(): Map<String, String>? {
        if (inBody) copyBody(null, Long.MAX_VALUE)
        if (finished) return null
        val headers = readHeaders()
        inBody = true
        return headers
    }

    /**
     * 把当前部分的内容写进 [output]（为 null 时丢掉），读到分隔符为止。内容超过 [limit] 字节时停下，
     * 抛出 [TooLargeException]，这时整个请求都不能再读了。
     */
    fun copyBody(output: OutputStream?, limit: Long): Long {
        var total = 0L
        while (true) {
            fill(delimiter.size)
            val found = indexOf(delimiter, start, end)
            val safeEnd = when {
                found >= 0 -> found
                eof -> throw IOException("请求在分隔符之前就结束了")
                // 末尾可能是分隔符的前半截，留着下次再看
                else -> maxOf(start, end - delimiter.size + 1)
            }
            val count = safeEnd - start
            if (count > 0) {
                total += count
                if (total > limit) throw TooLargeException()
                output?.write(buffer, start, count)
                start = safeEnd
            }
            if (found >= 0) {
                start = found + delimiter.size
                afterDelimiter()
                return total
            }
        }
    }

    /** 分隔符后面是 `--` 表示结束，否则是换行，接着是下一部分。 */
    private fun afterDelimiter() {
        inBody = false
        fill(2)
        if (end - start < 2) throw IOException("分隔符后面不完整")
        val first = buffer[start].toInt().toChar()
        val second = buffer[start + 1].toInt().toChar()
        start += 2
        when {
            first == '-' && second == '-' -> finished = true
            first == '\r' && second == '\n' -> Unit
            else -> throw IOException("分隔符后面不对")
        }
    }

    private fun readHeaders(): Map<String, String> {
        val headers = mutableMapOf<String, String>()
        var bytes = 0
        while (true) {
            val line = readLine()
            bytes += line.size + 2
            if (bytes > MAX_HEADER_BYTES) throw IOException("部分的头太长")
            if (line.isEmpty()) return headers
            val text = String(line, Charsets.UTF_8)
            val colon = text.indexOf(':')
            if (colon > 0) headers[text.substring(0, colon).trim().lowercase()] = text.substring(colon + 1).trim()
        }
    }

    private fun readLine(): ByteArray {
        val out = ByteArrayOutputStream()
        while (true) {
            fill(2)
            if (end - start < 1) throw IOException("请求在头里就结束了")
            val newline = indexOf(CRLF, start, end)
            if (newline >= 0) {
                out.write(buffer, start, newline - start)
                start = newline + 2
                return out.toByteArray()
            }
            // 留一个字节，可能是 \r
            val take = end - start - 1
            if (take <= 0 && eof) throw IOException("请求在头里就结束了")
            out.write(buffer, start, take.coerceAtLeast(0))
            start += take.coerceAtLeast(0)
            if (out.size() > MAX_HEADER_BYTES) throw IOException("部分的头太长")
        }
    }

    /** 让缓冲区里至少有 [wanted] 字节没读（读到结尾时可能更少）。 */
    private fun fill(wanted: Int) {
        if (end - start >= wanted || eof) return
        if (start > 0) {
            System.arraycopy(buffer, start, buffer, 0, end - start)
            end -= start
            start = 0
        }
        while (end - start < wanted && !eof) {
            val read = input.read(buffer, end, buffer.size - end)
            if (read < 0) eof = true else end += read
        }
    }

    private fun indexOf(pattern: ByteArray, from: Int, to: Int): Int {
        var i = from
        val last = to - pattern.size
        while (i <= last) {
            var j = 0
            while (j < pattern.size && buffer[i + j] == pattern[j]) j++
            if (j == pattern.size) return i
            i++
        }
        return -1
    }

    class TooLargeException : IOException("上传的文件太大")

    companion object {
        private const val BUFFER_BYTES = 64 * 1024
        private const val MAX_HEADER_BYTES = 8 * 1024
        private const val MAX_BOUNDARY_CHARS = 200
        private val CRLF = "\r\n".toByteArray(Charsets.ISO_8859_1)

        /** Content-Type 里的分隔符，比如 `multipart/form-data; boundary=----abc`。 */
        fun boundaryOf(contentType: String): String? {
            if (!contentType.trim().startsWith("multipart/form-data", ignoreCase = true)) return null
            return contentType.split(';').map { it.trim() }
                .firstOrNull { it.startsWith("boundary=", ignoreCase = true) }
                ?.substringAfter('=')?.trim()?.removeSurrounding("\"")
                ?.takeIf { it.isNotEmpty() && it.length <= MAX_BOUNDARY_CHARS }
        }

        /**
         * Content-Disposition 里的文件名。浏览器直接写 UTF-8 文件名，引号和换行写成 %22、%0D、%0A；
         * 没有文件名（普通的表单字段）时返回 null。
         */
        fun fileNameOf(disposition: String): String? {
            val name =
                quotedFileName(disposition) ?: UNQUOTED_FILE_NAME.find(disposition)?.groupValues?.get(1) ?: return null
            return name.trim()
                .replace("%22", "\"").replace("%0D", "").replace("%0A", "").replace("\\\"", "\"")
                .takeIf { it.isNotEmpty() }
        }

        /** 引号里的文件名，里面的引号前面有反斜杠。用一个正则写完的话，名字很长时电脑上的 Java（单元测试）会栈溢出。 */
        private fun quotedFileName(disposition: String): String? {
            val start = (QUOTED_FILE_NAME.find(disposition) ?: return null).range.last + 1
            var end = start
            while (end < disposition.length && disposition[end] != '"') end += if (disposition[end] == '\\') 2 else 1
            return if (end < disposition.length) disposition.substring(start, end) else null
        }

        private val QUOTED_FILE_NAME = Regex("""(?:^|;)\s*filename="""", RegexOption.IGNORE_CASE)
        private val UNQUOTED_FILE_NAME = Regex("""(?:^|;)\s*filename=([^;]+)""", RegexOption.IGNORE_CASE)
    }
}
