package io.github.gladtbam.koi.player.engine

import kotlin.math.abs

/**
 * MKV 索引（Cues）里列的一句字幕：在第 [track] 条轨道，从 [time] 开始显示 [duration]，没写多久时为 null，
 * 单位都是文件自己的刻度。内容在文件第 [cluster] 字节开始的那个 Cluster 里，从它的内容算起第 [offset] 字节。
 */
internal class SubtitleLine(val track: Int, val time: Long, val duration: Long?, val cluster: Long, val offset: Long) {
    /** 大约在文件的哪里，Cluster 开头的几个字节没有算。 */
    val position: Long get() = cluster + offset
}

/**
 * 索引里列的所有字幕。多的有几万句，所以放在数组里，不一句一个对象。
 * 边读索引边 [add]，读完交出去以后不再变。一个刻度是 [scaleNs] 纳秒。
 */
internal class SubtitleLineIndex(private val scaleNs: Long) {
    private class Lines {
        var values = LongArray(FIELDS * 64)
        var count = 0
    }

    private val tracks = HashMap<Int, Lines>()
    private var total = 0

    fun add(line: SubtitleLine) {
        if (total == MAX_LINES) return
        total++
        val lines = tracks.getOrPut(line.track) { Lines() }
        val start = lines.count++ * FIELDS
        if (start == lines.values.size) lines.values = lines.values.copyOf(start * 2)
        lines.values[start] = line.time
        lines.values[start + 1] = line.duration ?: UNKNOWN
        lines.values[start + 2] = line.cluster
        lines.values[start + 3] = line.offset
    }

    /**
     * 在文件的 [readFrom] 之前、自己读不到的几句：先是 [fromUs] 时在显示的，晚开始的在前，最多在 [MAX_PLACES] 处。
     * 特效字幕一下有几十上百句，多半紧挨着，一处的一次就能读来，见 [NearbyPieceReader]；处数多了要读很久。
     * 再是之后到 [positionUs] 开始的，字幕往后挪了才有，按先后，最多 [MAX_NEXT] 句。
     *
     * 没写显示多久的（图形字幕多半没写）只看 [fromUs] 前最近的一句，太久以前的多半已经不显示了。
     */
    fun shownAt(track: Int, fromUs: Long, positionUs: Long, readFrom: Long): List<SubtitleLine> {
        val lines = tracks[track] ?: return emptyList()
        val shown = ArrayList<SubtitleLine>()
        val next = ArrayList<SubtitleLine>()
        var latest: SubtitleLine? = null
        for (start in 0 until lines.count * FIELDS step FIELDS) {
            val time = lines.values[start]
            val timeUs = us(time)
            if (timeUs > positionUs || lines.values[start + 2] >= readFrom) continue
            val duration = lines.values[start + 1].takeIf { it != UNKNOWN }
            when {
                timeUs > fromUs -> next += lines.at(track, start)
                duration != null -> if (us(time + duration) > fromUs) shown += lines.at(track, start)
                fromUs - timeUs <= MAX_UNKNOWN_US && (latest == null || time >= latest.time) ->
                    latest = lines.at(track, start)
            }
        }
        return nearby((shown + listOfNotNull(latest)).sortedByDescending { it.time }) +
            next.sortedBy { it.time }.take(MAX_NEXT)
    }

    /** [lines] 里最前面 [MAX_PLACES] 处的，同一处的排在一起，按在文件里的先后。 */
    private fun nearby(lines: List<SubtitleLine>): List<SubtitleLine> {
        val places = ArrayList<MutableList<SubtitleLine>>()
        for (line in lines) {
            val place = places.firstOrNull { abs(it.first().position - line.position) <= NearbyPieceReader.REACH / 2 }
            when {
                place != null -> place += line
                places.size < MAX_PLACES -> places += mutableListOf(line)
            }
        }
        return places.flatMap { place -> place.sortedBy { it.position } }.take(MAX_SHOWN)
    }

    /** 同一条轨道里紧挨着 [line] 的前一句。 */
    fun before(line: SubtitleLine): SubtitleLine? {
        val lines = tracks[line.track] ?: return null
        val start = (0 until lines.count * FIELDS step FIELDS).filter { lines.values[it] < line.time }
            .maxByOrNull { lines.values[it] } ?: return null
        return lines.at(line.track, start)
    }

    private fun Lines.at(track: Int, start: Int) = SubtitleLine(
        track,
        time = values[start],
        duration = values[start + 1].takeIf { it != UNKNOWN },
        cluster = values[start + 2],
        offset = values[start + 3],
    )

    private fun us(time: Long): Long = time * scaleNs / 1_000

    companion object {
        private const val FIELDS = 4
        private const val UNKNOWN = -1L

        /** 一句占 32 字节。 */
        private const val MAX_LINES = 60_000
        const val MAX_PLACES = 4
        const val MAX_SHOWN = 200
        const val MAX_NEXT = 8
        private const val MAX_UNKNOWN_US = 10_000_000L
    }
}

/** 读索引时，从一个个元素里拼出 [SubtitleLineIndex]，读完交给 [onRead]。 */
internal class SubtitleCueReader(private val onRead: (SubtitleLineIndex) -> Unit) {
    /** 字幕轨的轨道号，别的轨道不记。 */
    val tracks = HashSet<Int>()

    private var segment = 0L
    private var scaleNs = DEFAULT_SCALE_NS
    private var index: SubtitleLineIndex? = null
    private var time = UNSET
    private val position = HashMap<Int, Long>()

    fun start(id: Int, contentPosition: Long) {
        when (id) {
            MatroskaIds.SEGMENT -> segment = contentPosition
            MatroskaIds.CUES -> index = SubtitleLineIndex(scaleNs)
            MatroskaIds.CUE_POINT -> time = UNSET
            MatroskaIds.CUE_TRACK_POSITIONS -> position.clear()
        }
    }

    fun integer(id: Int, value: Long) {
        when (id) {
            MatroskaIds.TIMECODE_SCALE -> scaleNs = value
            MatroskaIds.CUE_TIME -> time = value
            MatroskaIds.CUE_TRACK, MatroskaIds.CUE_CLUSTER_POSITION, MatroskaIds.CUE_RELATIVE_POSITION,
            MatroskaIds.CUE_DURATION,
            -> position[id] = value
        }
    }

    fun end(id: Int) {
        when (id) {
            MatroskaIds.CUE_TRACK_POSITIONS -> line()?.let { index?.add(it) }
            MatroskaIds.CUES -> {
                index?.let(onRead)
                index = null
            }
        }
    }

    /** 没写在 Cluster 里哪个位置的，要从头找，太费事，不要。 */
    private fun line(): SubtitleLine? {
        val track = position[MatroskaIds.CUE_TRACK]?.toInt()?.takeIf { it in tracks } ?: return null
        val cluster = position[MatroskaIds.CUE_CLUSTER_POSITION] ?: return null
        val offset = position[MatroskaIds.CUE_RELATIVE_POSITION] ?: return null
        if (time == UNSET) return null
        return SubtitleLine(track, time, position[MatroskaIds.CUE_DURATION], segment + cluster, offset)
    }

    private companion object {
        const val UNSET = -1L
        const val DEFAULT_SCALE_NS = 1_000_000L
    }
}
