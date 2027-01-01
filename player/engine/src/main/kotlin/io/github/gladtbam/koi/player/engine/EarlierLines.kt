package io.github.gladtbam.koi.player.engine

import android.util.Log
import androidx.core.net.toUri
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
 * [start]、[move] 和 [select] 在播放线程上用，[onIndex]、[onSeekMap]、[onRestarted] 和 [take] 在加载线程上用。
 */
internal class EarlierLines(
    private val connect: (url: String) -> PieceReader,
    /** 播到这个位置时这条字幕往后挪了多久，微秒：挪了的话，还在显示更早的。 */
    private val delayUs: (track: Int, positionUs: Long) -> Long = { _, _ -> 0 },
    private val run: (Runnable) -> Unit = { thread(name = "KoiEarlierLines", isDaemon = true, block = it::run) },
) {
    private var url: String? = null

    /** 选中的字幕轨，轨道号。 */
    private var tracks: List<Int> = emptyList()

    /** 画面是为了放这个位置，从它前面的关键帧开始读的。 */
    private var loadUs = 0L

    @Volatile
    private var index: SubtitleLineIndex? = null

    @Volatile
    private var seekMap: SeekMap? = null

    /** 每条字幕轨一个，读完了也留着，到下次重新读画面为止。 */
    @Volatile
    private var requests: List<Request> = emptyList()

    /** 加载线程已经从这个位置重新开始读。在这之前读来的交出去也没用，会和旧的内容一起清掉。 */
    @Volatile
    private var restartedAtUs = C.TIME_UNSET

    /** 从那以后交出去的几句，用在文件里的位置认。只在加载线程上用。 */
    private val taken = HashSet<Long>()

    /** 换了文件，不是从服务器读的不管；null 是不再读了。 */
    fun start(url: String?) {
        cancel()
        restartedAtUs = C.TIME_UNSET
        this.url = url?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
        index = null
        seekMap = null
        tracks = emptyList()
        loadUs = 0
    }

    /** 缓冲里没有 [positionUs]，要从它前面的关键帧重新读。 */
    fun move(positionUs: Long) {
        cancel()
        restartedAtUs = C.TIME_UNSET
        loadUs = positionUs
        request(tracks, positionUs)
    }

    /**
     * 播到 [positionUs] 时选中的字幕轨换成了 [tracks]，或者只换了音轨。
     * [nothingLoaded]：从这个位置起什么都还没读到，可能是要重新读，也可能正在读。
     */
    fun select(tracks: List<Int>, positionUs: Long, nothingLoaded: Boolean) {
        val added = tracks - this.tracks.toSet()
        this.tracks = tracks
        when {
            nothingLoaded && positionUs != loadUs -> move(positionUs)
            // 续播时总是这样：播放器先按自己的规则选轨，读出轨道后才换成记住的那条，这时画面已经在读了，不会重新读。
            // 也可能真的又从这里读一遍，分不出来，所以都再要一次，交过的不会再交，见 [take]
            nothingLoaded -> {
                cancel()
                request(tracks, positionUs)
            }
            else -> {
                val (kept, gone) = requests.partition { it.track in tracks }
                gone.forEach(Request::cancel)
                requests = kept
                request(added, positionUs)
            }
        }
    }

    /** 要 [positionUs] 时在显示、又在 [loadUs] 开始读的位置之前的。 */
    private fun request(tracks: List<Int>, positionUs: Long) {
        val url = url ?: return
        val index = index ?: return
        val readFrom = seekMap?.getSeekPoints(loadUs)?.first?.position ?: return
        for (track in tracks) {
            val fromUs = positionUs - delayUs(track, positionUs).coerceAtLeast(0)
            val lines = index.shownAt(track, fromUs, positionUs, readFrom)
            if (lines.isNotEmpty()) requests += Request(loadUs, track, lines, connect(url)).also(run)
        }
    }

    private fun cancel() {
        requests.forEach(Request::cancel)
        requests = emptyList()
    }

    fun onIndex(index: SubtitleLineIndex) {
        this.index = index
    }

    fun onSeekMap(seekMap: SeekMap) {
        this.seekMap = seekMap
    }

    fun onRestarted(positionUs: Long) {
        taken.clear()
        restartedAtUs = positionUs
    }

    /** 取走读来的一句；没有了或者还没读到时为 null。 */
    fun take(): LineBlock? {
        for (request in requests) {
            if (request.loadUs != restartedAtUs) continue
            while (true) {
                val (line, block) = request.ready.poll() ?: break
                // 同一句交两次的话，SRT 会叠着画两遍
                if (taken.add(line.cluster + line.offset)) return block
            }
        }
        return null
    }

    private class Request(
        val loadUs: Long,
        val track: Int,
        private val lines: List<SubtitleLine>,
        private val reader: PieceReader,
    ) : Runnable {
        val ready = ConcurrentLinkedQueue<Pair<SubtitleLine, LineBlock>>()

        @Volatile
        private var cancelled = false

        fun cancel() {
            cancelled = true
            reader.cancel()
        }

        override fun run() {
            for (line in lines) {
                try {
                    LineFinder(reader).find(line)?.let { ready += line to it }
                } catch (e: IOException) {
                    return giveUp(e)
                } catch (e: RuntimeException) {
                    // 系统的网络库偶尔抛别的异常，不能让应用崩溃
                    return giveUp(e)
                } catch (e: OutOfMemoryError) {
                    // 这里不是播放器的加载线程，没有人替它接住
                    return giveUp(e)
                }
                if (cancelled) return
            }
        }

        private fun giveUp(e: Throwable) {
            // 异常信息里可能有服务器地址，只记类型
            if (!cancelled) Log.i(TAG, "An earlier line was not read: ${e.javaClass.simpleName}")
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
        return if (clusterTime < 0) null else LineBlock(clusterTime, simple, bytes, duration)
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
        val tracks = selections.filterNotNull().filter { it.trackGroup.type == C.TRACK_TYPE_TEXT }
            .mapNotNull { it.selectedFormat.id?.toIntOrNull() }
        return period.selectTracks(selections, mayRetainStreamFlags, streams, streamResetFlags, positionUs)
            .also { lines.select(tracks, it, nothingLoaded(it)) }
    }

    // 内存里没有要去的位置时，前面读到的都清掉了；有的话，那一句也还在
    override fun seekToUs(positionUs: Long): Long =
        period.seekToUs(positionUs).also { if (nothingLoaded(it)) lines.move(it) }

    private fun nothingLoaded(positionUs: Long) = period.bufferedPositionUs == positionUs
}
