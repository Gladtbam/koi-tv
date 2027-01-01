package io.github.gladtbam.koi.player.engine

import java.io.ByteArrayOutputStream

/**
 * PGS 字幕的 .sup 文件是一串段，每段前面有 13 字节的头："PG"、4 字节 PTS、4 字节 DTS（都按 90 kHz 计）、
 * 1 字节段类型、2 字节段长度。一组画面（display set）从 PCS 段开始，到 END 段结束。
 *
 * Matroska 里的 PGS 样本就是一组画面里的各段去掉 "PG" 和两个时间戳，[PgsDecoder] 认的就是这个格式。
 */
internal object SupFormat {
    const val HEADER_SIZE = 13
    const val SEGMENT_PCS = 0x16
    const val SEGMENT_END = 0x80

    class SegmentHeader(val timeUs: Long, val type: Int, val size: Int)

    /** 文件开头是 "PG" 加 PCS 段时，认为是 .sup。 */
    fun looksLikeSup(header: ByteArray): Boolean =
        header.size >= HEADER_SIZE && hasMagic(header) && (header[10].toInt() and 0xFF) == SEGMENT_PCS

    /** 解析段头；开头不是 "PG" 时返回 null。 */
    fun parseHeader(header: ByteArray): SegmentHeader? {
        if (header.size < HEADER_SIZE || !hasMagic(header)) return null
        val pts = (header.u8(2) shl 24) or (header.u8(3) shl 16) or (header.u8(4) shl 8) or header.u8(5)
        val type = header.u8(10).toInt()
        val size = ((header.u8(11) shl 8) or header.u8(12)).toInt()
        // 90 kHz 换成微秒
        return SegmentHeader(timeUs = pts * 100 / 9, type = type, size = size)
    }

    /** PCS 段的内容 [payload] 说这组画面自带全部图片，不用前面的。 */
    fun startsAfresh(payload: ByteArray): Boolean = payload.size > STATE_OFFSET &&
        payload[STATE_OFFSET].toInt() and (PgsDecoder.EPOCH_START or PgsDecoder.ACQUISITION_POINT) != 0

    private const val STATE_OFFSET = 7

    private fun hasMagic(header: ByteArray) = header[0] == 'P'.code.toByte() && header[1] == 'G'.code.toByte()

    private fun ByteArray.u8(index: Int): Long = this[index].toLong() and 0xFF
}

/** 一组画面：开始时间、PCS 段头在文件里的位置，以及去掉 13 字节头、交给 [PgsDecoder] 的数据。 */
internal class SupDisplaySet(val timeUs: Long, val position: Long, val data: ByteArray)

/** 把一段段的数据拼成一组组画面。 */
internal class SupDisplaySetAssembler(private val maxSetBytes: Int = MAX_SET_BYTES) {
    private val buffer = ByteArrayOutputStream()
    private var timeUs = 0L
    private var position = -1L
    private var overflow = false

    /**
     * 加入一段（[headerPosition] 是它的段头在文件里的位置），凑齐一组时返回这一组。
     * 前一组没有 END 段就遇到下一个 PCS 时，前一组照样交出去；不在任何一组里的段丢掉。
     */
    fun add(header: SupFormat.SegmentHeader, headerPosition: Long, payload: ByteArray): SupDisplaySet? {
        var finished: SupDisplaySet? = null
        if (header.type == SupFormat.SEGMENT_PCS) {
            if (position >= 0) finished = finish()
            timeUs = header.timeUs
            position = headerPosition
        }
        if (position < 0) return finished
        if (buffer.size() + 3 + payload.size > maxSetBytes) {
            // 坏数据：这一组太大，整组不要
            overflow = true
        } else if (!overflow) {
            buffer.write(header.type)
            buffer.write(header.size shr 8)
            buffer.write(header.size and 0xFF)
            buffer.write(payload)
        }
        if (header.type == SupFormat.SEGMENT_END) finished = finish()
        return finished
    }

    /** 跳转后丢掉拼了一半的那组。 */
    fun reset() {
        buffer.reset()
        position = -1L
        overflow = false
    }

    private fun finish(): SupDisplaySet? {
        val set = if (overflow) null else SupDisplaySet(timeUs, position, buffer.toByteArray())
        reset()
        return set
    }

    private companion object {
        /** 一组画面最多 8 MB：一张 4K 全屏字幕的数据也远小于这个数。 */
        const val MAX_SET_BYTES = 8 * 1024 * 1024
    }
}

/**
 * 读到过的每组画面的开始时间和文件位置，跳转时用。.sup 文件没有索引，只能边读边记。
 *
 * 读取线程往里加，播放线程查，所以加了锁。
 */
internal class SupSeekIndex {
    private val timesUs = ArrayList<Long>()
    private val positions = ArrayList<Long>()

    /** 记下一组画面；跳转后重新读到已经记过的位置时不重复记。 */
    @Synchronized
    fun add(timeUs: Long, position: Long) {
        if (positions.isNotEmpty() && position <= positions.last()) return
        timesUs += timeUs
        positions += position
    }

    /**
     * 要显示 [timeUs] 时的字幕，该从哪组读起，返回（开始时间，文件位置）：不晚于它开始的最后一组；
     * 一组都没有时从文件开头读。还没读到那么远时，就是读到的最后一组，从那里接着往后读。
     */
    @Synchronized
    fun seekPoint(timeUs: Long): Pair<Long, Long> {
        var found = -1
        for (i in timesUs.indices) {
            if (timesUs[i] <= timeUs) found = i
        }
        return if (found < 0) 0L to 0L else timesUs[found] to positions[found]
    }
}
