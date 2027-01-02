package io.github.gladtbam.koi.core.data

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream

/** 最多复制 [limit] 字节到 [output]，返回复制了多少；超过上限时返回值等于 [limit]。 */
internal fun InputStream.copyAtMost(output: OutputStream, limit: Long): Long {
    val buffer = ByteArray(minOf(limit, COPY_BUFFER_BYTES).toInt())
    var total = 0L
    while (total < limit) {
        val read = read(buffer, 0, minOf(buffer.size.toLong(), limit - total).toInt())
        if (read < 0) break
        output.write(buffer, 0, read)
        total += read
    }
    return total
}

/** 读满 [limit] 字节，先到结尾时少一些。系统的 readNBytes 要 Android 13。 */
internal fun InputStream.readUpTo(limit: Int): ByteArray =
    ByteArrayOutputStream().also { copyAtMost(it, limit.toLong()) }.toByteArray()

private const val COPY_BUFFER_BYTES = 64 * 1024L
