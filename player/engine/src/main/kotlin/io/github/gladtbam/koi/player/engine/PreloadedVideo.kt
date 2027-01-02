package io.github.gladtbam.koi.player.engine

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.Closeable
import java.io.IOException
import java.io.InterruptedIOException

/**
 * 提前读好、放在内存里的一小部分视频：开头一段，和放在文件末尾的跳转索引。
 * 开始播放时先用它，读完再接着向服务器要，出画面不用等前几次请求。播起来以后就 [clear]，不一直占着内存。
 */
class PreloadedVideo internal constructor(
    internal val url: String,
    /** 整个文件的长度。 */
    internal val length: Long,
    parts: List<Part>,
) {
    internal class Part(val position: Long, val bytes: ByteArray) {
        val end: Long get() = position + bytes.size
    }

    // 播放器在加载线程上读，在主线程上清掉
    @Volatile
    private var parts = parts

    internal fun partAt(position: Long): Part? = parts.firstOrNull { position in it.position until it.end }

    internal fun clear() {
        parts = emptyList()
    }

    /** [player] 播起来以后就 [clear]。 */
    internal fun clearOncePlaying(player: Player) = player.addListener(
        object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState != Player.STATE_READY) return
                clear()
                player.removeListener(this)
            }
        },
    )

    /** 一共读了多少字节。 */
    internal val sizeBytes: Int get() = parts.sumOf { it.bytes.size }
}

/** 从某个位置打开的文件，[length] 是从那里到结尾还有多少字节，不知道时是 [C.LENGTH_UNSET]。 */
internal class OpenedFile(val length: Long, reader: DataReader, private val onClose: () -> Unit) :
    DataReader by reader,
    Closeable {
    override fun close() = onClose()
}

/** 读 [PreloadedVideo]，[open] 打开一个地址的某个位置。在后台线程上用，线程被中断时停下。 */
internal class VideoPreloader(private val open: (url: String, position: Long) -> OpenedFile) {

    /** 读 [url] 的前 [headBytes] 字节和跳转索引。服务器不说文件多长时返回 null，播放时照常。 */
    fun load(url: String, headBytes: Int): PreloadedVideo? {
        val length: Long
        val head = open(url, 0).use { file ->
            length = file.length
            if (length == C.LENGTH_UNSET.toLong() || length <= 0) return null
            file.readUpTo(minOf(headBytes.toLong(), length).toInt())
        }
        val parts = listOfNotNull(PreloadedVideo.Part(0, head), loadIndex(url, head, length))
        return PreloadedVideo(url, length, parts)
    }

    /** 索引在开头那一段里、太大或者读不懂时返回 null。 */
    private fun loadIndex(url: String, head: ByteArray, length: Long): PreloadedVideo.Part? {
        val position = VideoIndex.position(head, length)?.takeIf { it >= head.size } ?: return null
        return open(url, position).use { file ->
            val header = file.readUpTo(VideoIndex.HEADER_BYTES)
            val size = VideoIndex.size(header)?.takeIf { it in header.size..MAX_INDEX_BYTES } ?: return null
            PreloadedVideo.Part(position, header + file.readUpTo(size.toInt() - header.size))
        }
    }

    /** 读满 [count] 字节，文件先结束时少一些。 */
    private fun DataReader.readUpTo(count: Int): ByteArray {
        val bytes = ByteArray(count)
        var filled = 0
        while (filled < count) {
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
            val read = read(bytes, filled, minOf(count - filled, CHUNK_BYTES))
            if (read == C.RESULT_END_OF_INPUT) return bytes.copyOf(filled)
            filled += read
        }
        return bytes
    }

    private companion object {
        const val CHUNK_BYTES = 64 * 1024

        /** 两小时的电影索引一般不到 1 MB。 */
        const val MAX_INDEX_BYTES = 4L * 1024 * 1024
    }
}

/** 用 [dataSources] 打开文件，给 [VideoPreloader] 用。 */
@OptIn(UnstableApi::class)
internal fun videoPreloader(dataSources: DataSource.Factory) = VideoPreloader { url, position ->
    val source = dataSources.createDataSource()
    val length = try {
        source.open(DataSpec.Builder().setUri(url).setPosition(position).build())
    } catch (e: IOException) {
        source.close()
        throw e
    }
    OpenedFile(length, source, source::close)
}

/** 从视频开头看出跳转索引在文件的哪里：MKV 的 Cues、MP4 的 moov，常放在文件末尾，播放器要先跳过去读。 */
internal object VideoIndex {
    const val HEADER_BYTES = 16

    /** 没有、已经在 [head] 里的，或者读不懂（包括文件太短）时返回 null。 */
    fun position(head: ByteArray, length: Long): Long? = if (head.size < HEADER_BYTES) {
        null
    } else {
        (matroskaCues(head) ?: mp4Moov(head))?.takeIf { it in 1 until length - HEADER_BYTES }
    }

    /** 索引连同它的头一共多长，[header] 是开头的 [HEADER_BYTES] 字节；没读满时返回 null。 */
    fun size(header: ByteArray): Long? {
        if (header.size < HEADER_BYTES) return null
        EbmlElements(header).next(allowTruncated = true)?.takeIf {
            it.id == MatroskaIds.CUES
        }?.let { return it.start + it.size }
        return if (boxType(header, 0) == "moov") boxSize(header, 0) else null
    }

    private fun matroskaCues(head: ByteArray): Long? {
        val top = EbmlElements(head)
        if (top.next()?.id != MatroskaIds.EBML) return null
        val segment = top.next(allowTruncated = true)?.takeIf { it.id == MatroskaIds.SEGMENT } ?: return null
        val elements = EbmlElements(head, segment.start)
        while (true) {
            val element = elements.next() ?: return null
            when (element.id) {
                MatroskaIds.SEEK_HEAD -> {
                    val content = head.copyOfRange(element.start, element.start + element.size.toInt())
                    return NestedSeekHead.cuesPosition(content)?.let { segment.start + it }
                }
                MatroskaIds.CLUSTER -> return null
            }
        }
    }

    private fun mp4Moov(head: ByteArray): Long? {
        if (boxType(head, 0) != "ftyp") return null
        var offset = 0L
        // 坏文件里写的长度可能大得离谱，加起来会变成负数
        while (offset in 0..head.size - HEADER_BYTES) {
            val size = boxSize(head, offset.toInt()) ?: return null
            when (boxType(head, offset.toInt())) {
                "moov" -> return null
                "mdat" -> return offset + size
            }
            offset += size
        }
        return null
    }

    private fun boxType(data: ByteArray, offset: Int): String = String(data, offset + 4, 4, Charsets.ISO_8859_1)

    /** 长度写在前 4 个字节，是 1 时写在类型后面的 8 个字节；0（一直到文件末尾）当作不知道。 */
    private fun boxSize(data: ByteArray, offset: Int): Long? {
        fun integer(from: Int, count: Int) =
            (from until from + count).fold(0L) { value, i -> value shl 8 or (data[i].toLong() and 0xFF) }
        val size = integer(offset, 4)
        return (if (size == 1L) integer(offset + 8, 8) else size).takeIf { it >= 8 }
    }
}

/** 从 [position] 起一共 [length] 字节：先给内存里的 [part]，给完用 [openRest] 从那里打开文件接着读。 */
internal class PreloadedReader(
    private val part: PreloadedVideo.Part,
    private var position: Long,
    length: Long,
    private val openRest: (position: Long) -> DataReader,
) : DataReader {
    private var remaining = length
    private var rest: DataReader? = null

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        val left = part.end - position
        val read = if (left > 0) {
            val count = minOf(length.toLong(), left, remaining).toInt()
            part.bytes.copyInto(
                buffer,
                offset,
                (position - part.position).toInt(),
                (position - part.position).toInt() + count,
            )
            count
        } else {
            (rest ?: openRest(position).also { rest = it }).read(buffer, offset, length)
        }
        if (read > 0) {
            position += read
            remaining -= read
        }
        return read
    }
}

/** 要读的位置在 [video] 里时从内存给，给完再从 [upstream] 接着读；其他的直接交给 [upstream]。 */
@OptIn(UnstableApi::class)
internal class PreloadedDataSource(private val upstream: DataSource, private val video: PreloadedVideo) : DataSource {

    private var dataSpec: DataSpec? = null
    private var reader: DataReader = upstream
    private var upstreamUsed = false

    override fun open(dataSpec: DataSpec): Long {
        this.dataSpec = dataSpec
        val position = dataSpec.position
        val part = if (dataSpec.uri.toString() == video.url) video.partAt(position) else null
        if (part == null) {
            reader = upstream
            return openUpstream(dataSpec)
        }
        val length = if (dataSpec.length == C.LENGTH_UNSET.toLong()) video.length - position else dataSpec.length
        reader = PreloadedReader(part, position, length) { from ->
            openUpstream(dataSpec.subrange(from - position))
            upstream
        }
        return length
    }

    private fun openUpstream(dataSpec: DataSpec): Long {
        upstreamUsed = true
        return upstream.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = reader.read(buffer, offset, length)

    override fun getUri(): Uri? = if (upstreamUsed) upstream.uri else dataSpec?.uri

    override fun getResponseHeaders(): Map<String, List<String>> =
        if (upstreamUsed) upstream.responseHeaders else emptyMap()

    override fun addTransferListener(transferListener: TransferListener) =
        upstream.addTransferListener(transferListener)

    override fun close() {
        reader = upstream
        dataSpec = null
        if (upstreamUsed) {
            upstreamUsed = false
            upstream.close()
        }
    }

    class Factory(private val upstream: DataSource.Factory, private val video: PreloadedVideo) : DataSource.Factory {
        override fun createDataSource(): DataSource = PreloadedDataSource(upstream.createDataSource(), video)
    }
}
