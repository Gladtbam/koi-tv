package io.github.gladtbam.koi.player.engine

import android.net.Uri
import android.util.Log
import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SampleStream
import androidx.media3.exoplayer.source.WrappingMediaSource
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.upstream.Allocator
import androidx.media3.extractor.SeekMap
import java.io.IOException
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.concurrent.thread

/** 读文件里的一小段。 */
internal interface PieceReader {
    /** 从 [position] 起读 [length] 字节，到文件末尾时少一些。 */
    @Throws(IOException::class)
    fun read(position: Long, length: Int): ByteArray

    /** 让正在读的线程马上停下，以后也不能再读。可以在别的线程上调用。 */
    fun cancel()
}

/** 单独读来的一句字幕，和 [KoiMatroskaExtractor] 边播边读时遇到的一样，由它交给播放器。 */
internal class LineBlock(
    /** 所在的 Cluster 的时间，[block] 里的时间从它算起。 */
    val clusterTime: Long,
    /** [block] 是 SimpleBlock 的内容，不是 Block 的。 */
    val simple: Boolean,
    val block: ByteArray,
    val duration: Long?,
)

/**
 * 从中间开始放（接着上次的位置、跳得远、换画质）时，正在显示的那句字幕常常在开始读的位置之前，读不到，
 * 要等下一句才有字幕。MKV 的索引里一般列着每句字幕在文件的哪里，照着它把那一句单独读来。
 *
 * 和读画面同时进行，不拖慢开始播放：晚到就晚一点显示，读不到就和没有这个功能一样。
 * 只看选中的字幕轨，那时没有字幕在显示就不读，所以多数跳转不会多发请求。
 *
 * [start]、[move] 和 [tracks] 在播放线程上用，[onIndex]、[onSeekMap]、[onRestarted] 和 [take] 在加载线程上用。
 */
internal class EarlierLines(
    private val connect: (url: String) -> PieceReader,
    /** 播到这个位置时字幕往后挪了多久，微秒：挪了的话，更早的也还在显示。 */
    private val delayUs: (positionUs: Long) -> Long = { 0 },
    private val run: (Runnable) -> Unit = { thread(name = "KoiEarlierLines", isDaemon = true, block = it::run) },
) {
    /** 选中的字幕轨，轨道号。 */
    var tracks: List<Int> = emptyList()

    private var url: String? = null

    @Volatile
    private var index: SubtitleLineIndex? = null

    @Volatile
    private var seekMap: SeekMap? = null

    @Volatile
    private var request: Request? = null

    /** 加载线程已经从这个位置重新开始读。在这之前读来的交出去也没用，会和旧的内容一起清掉。 */
    @Volatile
    private var restartedAtUs = C.TIME_UNSET

    /** 换了文件，不是从服务器读的不管；null 是不再读了。 */
    fun start(url: String?) {
        stop()
        this.url = url?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
        index = null
        seekMap = null
        tracks = emptyList()
    }

    /** 缓冲里没有 [positionUs]，要从它前面的关键帧重新读。 */
    fun move(positionUs: Long) {
        stop()
        val url = url ?: return
        val index = index ?: return
        val readFrom = seekMap?.getSeekPoints(positionUs)?.first?.position ?: return
        val fromUs = positionUs - delayUs(positionUs).coerceAtLeast(0)
        val lines = tracks.flatMap { index.shownAt(it, fromUs, positionUs, readFrom) }
        if (lines.isEmpty()) return
        request = Request(positionUs, lines, connect(url)).also(run)
    }

    private fun stop() {
        restartedAtUs = C.TIME_UNSET
        request?.cancel()
        request = null
    }

    fun onIndex(index: SubtitleLineIndex) {
        this.index = index
    }

    fun onSeekMap(seekMap: SeekMap) {
        this.seekMap = seekMap
    }

    fun onRestarted(positionUs: Long) {
        restartedAtUs = positionUs
    }

    /** 取走读来的一句；没有了或者还没读到时为 null。 */
    fun take(): LineBlock? = request?.takeIf { it.positionUs == restartedAtUs }?.ready?.poll()

    private class Request(
        val positionUs: Long,
        private val lines: List<SubtitleLine>,
        private val reader: PieceReader,
    ) : Runnable {
        val ready = ConcurrentLinkedQueue<LineBlock>()

        @Volatile
        private var cancelled = false

        fun cancel() {
            cancelled = true
            reader.cancel()
        }

        override fun run() {
            for (line in lines) {
                try {
                    LineFinder(reader).find(line)?.let(ready::add)
                } catch (e: IOException) {
                    // 异常信息里可能有服务器地址，只记类型
                    if (!cancelled) Log.i(TAG, "An earlier line was not read: ${e.javaClass.simpleName}")
                    return
                }
                if (cancelled) return
            }
        }
    }

    private companion object {
        const val TAG = "KoiEarlierLines"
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
        for (skip in 0..MAX_CLUSTER_HEADER - MIN_CLUSTER_HEADER) {
            val element = EbmlElements(piece, skip).next(allowTruncated = true) ?: continue
            val simple = element.id == MatroskaIds.SIMPLE_BLOCK
            if (!simple && element.id != MatroskaIds.BLOCK_GROUP) continue
            if (element.size !in 1..MAX_LINE_BYTES) continue
            if (trackIn(piece, element, simple) != line.track.toLong()) continue
            val end = element.start + element.size.toInt()
            val content = when {
                end <= piece.size -> piece.copyOfRange(element.start, end)
                else -> reader.read(start + element.start, element.size.toInt())
            }
            if (content.size < element.size) return null
            return if (simple) block(line, content, null, simple = true) else fromGroup(line, content)
        }
        return null
    }

    private fun trackIn(piece: ByteArray, element: EbmlElements.Element, simple: Boolean): Long? {
        if (simple) return EbmlElements(piece, element.start).number()
        val children = EbmlElements(piece, element.start)
        while (true) {
            val child = children.next(allowTruncated = true) ?: return null
            if (child.id == MatroskaIds.BLOCK) return EbmlElements(piece, child.start).number()
        }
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

    /** Block 开头是轨道号，后面两个字节是从 Cluster 算起的时间，有正负。 */
    private fun block(line: SubtitleLine, bytes: ByteArray, duration: Long?, simple: Boolean): LineBlock? {
        val header = EbmlElements(bytes)
        header.number() ?: return null
        val at = header.position
        if (bytes.size < at + 3) return null
        val relative = (bytes[at].toInt() shl 8 or (bytes[at + 1].toInt() and 0xFF)).toShort()
        val clusterTime = line.time - relative
        return if (clusterTime < 0) null else LineBlock(clusterTime, simple, bytes, duration)
    }

    private companion object {
        const val MIN_CLUSTER_HEADER = 5
        const val MAX_CLUSTER_HEADER = 12

        /** 1 PB，没有这么大的文件。 */
        const val MAX_POSITION = 1L shl 50

        /** 文字字幕一句几十到几百字节，一次就够；带图片的大一些，再读一次。 */
        const val PIECE_BYTES = 16 * 1024
        const val MAX_LINE_BYTES = 256 * 1024L
    }
}

/** 从服务器读，每段一个连接。 */
internal class HttpPieceReader(private val sources: ServerHttpDataSource.Factory, url: String) : PieceReader {
    private val uri = Uri.parse(url)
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

/** 视频本身，跳转时让 [lines] 去读正在显示的那句字幕。 */
internal class EarlierLinesSource(source: MediaSource, private val url: String?, private val lines: EarlierLines) :
    WrappingMediaSource(source) {

    override fun createPeriod(id: MediaSource.MediaPeriodId, allocator: Allocator, startPositionUs: Long): MediaPeriod {
        lines.start(url)
        return EarlierLinesPeriod(super.createPeriod(id, allocator, startPositionUs), lines)
    }

    override fun releasePeriod(mediaPeriod: MediaPeriod) {
        lines.start(null)
        super.releasePeriod((mediaPeriod as EarlierLinesPeriod).period)
    }
}

internal class EarlierLinesPeriod(period: MediaPeriod, private val lines: EarlierLines) : ForwardingPeriod(period) {

    override fun selectTracks(
        selections: Array<out ExoTrackSelection?>,
        mayRetainStreamFlags: BooleanArray,
        streams: Array<out SampleStream?>,
        streamResetFlags: BooleanArray,
        positionUs: Long,
    ): Long {
        // MKV 里的轨道，格式 ID 就是轨道号
        lines.tracks = selections.filterNotNull().filter { it.trackGroup.type == C.TRACK_TYPE_TEXT }
            .mapNotNull { it.selectedFormat.id?.toIntOrNull() }
        return period.selectTracks(selections, mayRetainStreamFlags, streams, streamResetFlags, positionUs)
            .also(::onMoved)
    }

    override fun seekToUs(positionUs: Long): Long = period.seekToUs(positionUs).also(::onMoved)

    private fun onMoved(actualUs: Long) {
        // 内存里没有要去的位置时，前面读到的都清掉了；有的话，那一句也还在
        if (period.bufferedPositionUs == actualUs) lines.move(actualUs)
    }
}
