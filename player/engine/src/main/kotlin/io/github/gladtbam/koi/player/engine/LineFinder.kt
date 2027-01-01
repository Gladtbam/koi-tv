package io.github.gladtbam.koi.player.engine

import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import java.io.IOException
import java.util.zip.DataFormatException
import java.util.zip.Inflater

/** 读文件里的一小段。 */
internal interface PieceReader {
    /** 从 [position] 起读 [length] 字节，到文件末尾时少一些。 */
    @Throws(IOException::class)
    fun read(position: Long, length: Int): ByteArray

    /** 让正在读的线程马上停下，以后也不能再读。可以在别的线程上调用。 */
    fun cancel()
}

/** 要读的几处离得近时一次读来：每读一次都要重新连接服务器。[positions] 是一共要从哪里读起，大致就行。 */
internal class NearbyPieceReader(private val reader: PieceReader, positions: List<Long>) : PieceReader {
    /** 还没读到的几处。 */
    private val left = positions.toMutableSet()
    private var start = 0L
    private var piece = ByteArray(0)

    /** [piece] 到了文件末尾，后面没有了。 */
    private var ended = false

    override fun read(position: Long, length: Int): ByteArray {
        val skip = position - start
        if (skip !in 0..piece.size || (skip + length > piece.size && !ended)) {
            val farthest = left.filter { it in position..position + REACH }.maxOrNull()
            val size = if (farthest == null) length else (farthest - position).toInt() + CLUSTER_HEADER + length
            piece = reader.read(position, size)
            ended = piece.size < size
            start = position
            left.removeAll { it in position - CLUSTER_HEADER..(farthest ?: position) }
        }
        val from = (position - start).toInt()
        return piece.copyOfRange(from, minOf(from + length, piece.size))
    }

    override fun cancel() = reader.cancel()

    companion object {
        const val REACH = 128 * 1024

        /** [positions] 里没有算的那几个字节。 */
        private const val CLUSTER_HEADER = 12
    }
}

/** 单独读来的一句字幕，和 [KoiMatroskaExtractor] 边播边读时遇到的一样，由它交给播放器。 */
internal class LineBlock(
    /** 所在的 Cluster 的时间，[block] 里的时间从它算起。 */
    val clusterTime: Long,
    /** [block] 是 SimpleBlock 的内容，不是 Block 的。 */
    val simple: Boolean,
    val block: ByteArray,
    val duration: Long?,
    /** [block] 里从第几个字节起是字幕的内容。 */
    private val dataStart: Int,
) {
    /** 是图形字幕里的一组画面，而且接着前面几组，见 [PgsDecoder.continuesEarlier]。 */
    fun continuesEarlier(shown: Boolean): Boolean {
        if (dataStart >= block.size) return false
        val start = ByteArray(PgsDecoder.START_BYTES)
        // 常常用 zlib 压缩着，见 [KoiMatroskaExtractor]
        if (block[dataStart] == ZLIB) {
            val inflater = Inflater()
            try {
                inflater.setInput(block, dataStart, block.size - dataStart)
                inflater.inflate(start)
            } catch (_: DataFormatException) {
                return false
            } finally {
                inflater.end()
            }
        } else {
            block.copyInto(start, 0, dataStart, minOf(block.size, dataStart + start.size))
        }
        return PgsDecoder.continuesEarlier(start, shown)
    }

    private companion object {
        const val ZLIB: Byte = 0x78
    }
}

/** 照着索引找到一句字幕的内容。 */
internal class LineFinder(private val reader: PieceReader) {

    /** 索引写错了、不是这条轨道的，返回 null。 */
    fun find(line: SubtitleLine): LineBlock? {
        // 位置从 Cluster 的内容算起，内容前面有 5 到 12 字节的开头，长短只能试：多数软件写的是 12 字节以内的某一种
        val start = line.cluster + MIN_CLUSTER_HEADER + line.offset
        // 索引写坏时什么数都可能有
        if (start !in 0..MAX_POSITION) return null
        val piece = reader.read(start, PIECE_BYTES)
        // 试错的那几种，读到的是上一段内容的末尾，偶尔也像一句字幕，所以下面查得严，不对就接着试
        return (0..MAX_CLUSTER_HEADER - MIN_CLUSTER_HEADER).firstNotNullOfOrNull { lineAt(line, start, piece, it) }
    }

    /** [piece] 从文件的 [start] 开始，看其中第 [skip] 字节起是不是 [line]。 */
    private fun lineAt(line: SubtitleLine, start: Long, piece: ByteArray, skip: Int): LineBlock? {
        val element = EbmlElements(piece, skip).next(allowTruncated = true) ?: return null
        val simple = element.id == MatroskaIds.SIMPLE_BLOCK
        if (!simple && element.id != MatroskaIds.BLOCK_GROUP) return null
        if (element.size !in 1..MAX_LINE_BYTES) return null
        if (trackIn(piece, element, simple) != line.track.toLong()) return null
        val end = element.start + element.size.toInt()
        val content = when {
            end <= piece.size -> piece.copyOfRange(element.start, end)
            else -> reader.read(start + element.start, element.size.toInt())
        }
        if (content.size < element.size) return null
        return if (simple) block(line, content, null, simple = true) else fromGroup(line, content)
    }

    private fun trackIn(piece: ByteArray, element: EbmlElements.Element, simple: Boolean): Long? {
        if (simple) return EbmlElements(piece, element.start).number()
        val end = element.start + element.size
        val children = EbmlElements(piece, element.start)
        while (children.position < end) {
            val child = children.next(allowTruncated = true) ?: return null
            if (child.id == MatroskaIds.BLOCK) return EbmlElements(piece, child.start).number()
        }
        return null
    }

    private fun fromGroup(line: SubtitleLine, content: ByteArray): LineBlock? {
        val children = EbmlElements(content)
        var block: ByteArray? = null
        var duration: Long? = null
        while (true) {
            val child = children.next() ?: break
            when (child.id) {
                MatroskaIds.BLOCK -> block = content.copyOfRange(child.start, child.start + child.size.toInt())
                MatroskaIds.BLOCK_DURATION -> duration = children.integer(child)
            }
        }
        return block?.let { block(line, it, duration, simple = false) }
    }

    /** Block 开头是轨道号，后面两个字节是从 Cluster 算起的时间，有正负，再后面一个字节是标志。 */
    private fun block(line: SubtitleLine, bytes: ByteArray, duration: Long?, simple: Boolean): LineBlock? {
        val header = EbmlElements(bytes)
        header.number() ?: return null
        val at = header.position
        if (bytes.size < at + 3) return null
        // 几帧合在一起的，字幕不会这样写
        if (bytes[at + 2].toInt() and LACING != 0) return null
        val relative = (bytes[at].toInt() shl 8 or (bytes[at + 1].toInt() and 0xFF)).toShort()
        val clusterTime = line.time - relative
        return if (clusterTime < 0) null else LineBlock(clusterTime, simple, bytes, duration, dataStart = at + 3)
    }

    private companion object {
        const val MIN_CLUSTER_HEADER = 5
        const val MAX_CLUSTER_HEADER = 12
        const val LACING = 0x06

        /** 1 PB，没有这么大的文件。 */
        const val MAX_POSITION = 1L shl 50

        /** 文字字幕一句几十到几百字节，一次就够；带图片的大一些，再读一次。 */
        const val PIECE_BYTES = 16 * 1024
        const val MAX_LINE_BYTES = 256 * 1024L
    }
}

/** 从服务器读，每段一个连接。 */
internal class HttpPieceReader(private val sources: ServerHttpDataSource.Factory, url: String) : PieceReader {
    private val uri = url.toUri()
    private var source: ServerHttpDataSource? = null
    private var cancelled = false

    override fun read(position: Long, length: Int): ByteArray {
        val opened = sources.createDataSource(partialOnly = true)
        synchronized(this) {
            if (cancelled) throw IOException("Cancelled")
            source = opened
        }
        try {
            opened.open(DataSpec(uri, position, length.toLong()))
            val bytes = ByteArray(length)
            var size = 0
            while (size < length) {
                val read = opened.read(bytes, size, length - size)
                if (read == C.RESULT_END_OF_INPUT) break
                size += read
            }
            return if (size == length) bytes else bytes.copyOf(size)
        } finally {
            opened.close()
        }
    }

    @Synchronized
    override fun cancel() {
        cancelled = true
        source?.cancel()
    }
}
