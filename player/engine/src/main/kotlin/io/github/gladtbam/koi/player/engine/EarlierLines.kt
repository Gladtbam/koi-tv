package io.github.gladtbam.koi.player.engine

import android.util.Log
import androidx.media3.common.C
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
            if (lines.isEmpty()) continue
            val reader = NearbyPieceReader(connect(url), lines.map { it.position })
            requests += Request(loadUs, track, lines, index, reader).also(run)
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
        private val index: SubtitleLineIndex,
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
                    ready += read(line)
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

        /** 图形字幕可能要接着前面几组才画得出来，那几组也读来，排在前面。 */
        private fun read(line: SubtitleLine): List<Pair<SubtitleLine, LineBlock>> {
            val blocks = ArrayDeque<Pair<SubtitleLine, LineBlock>>()
            var next = line
            while (!cancelled && blocks.size < MAX_CONTINUED) {
                val block = LineFinder(reader).find(next) ?: break
                blocks.addFirst(next to block)
                if (!block.continuesEarlier(shown = next == line)) break
                next = index.before(next) ?: break
            }
            return blocks
        }

        private fun giveUp(e: Throwable) {
            // 异常信息里可能有服务器地址，只记类型
            if (!cancelled) Log.i(TAG, "An earlier line was not read: ${e.javaClass.simpleName}")
        }
    }

    private companion object {
        const val TAG = "KoiEarlierLines"

        /** 淡入的字幕一组只差一点颜色，往前找太多组就要等很久。 */
        const val MAX_CONTINUED = 16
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
