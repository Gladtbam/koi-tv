package io.github.gladtbam.koi.player.engine

import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.util.Log
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import java.io.EOFException
import java.util.zip.DataFormatException
import java.util.zip.Inflater

/**
 * 把每个样本用 zlib 解压后再交给 [delegate]。
 *
 * Matroska 允许按轨道压缩样本：ContentCompression 不写算法时默认就是 zlib，每个样本单独压缩。
 * mkvmerge 默认这样压缩 PGS 字幕，Media3 却只支持"头部剥离"这一种，zlib 压缩的样本原样往下传，
 * 字幕解析器认不出来，选中了也不显示。
 *
 * 样本数据先攒起来，等 [sampleMetadata] 说明哪一段属于这个样本时再解压。解压失败的样本原样交出，
 * 和没有这层时一样，第一次失败时调用 [onNotZlib]。
 */
internal class ZlibTrackOutput(private val delegate: TrackOutput, private val onNotZlib: () -> Unit = {}) :
    TrackOutput {

    private var pending = ByteArray(INITIAL_CAPACITY)
    private var pendingLength = 0

    private val inflater = Inflater()
    private var inflated = ByteArray(INITIAL_CAPACITY)
    private val forward = ArrayReader()
    private var reportedFailure = false

    override fun durationUs(durationUs: Long) = delegate.durationUs(durationUs)

    override fun format(format: Format) = delegate.format(format)

    override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int {
        ensureCapacity(pendingLength + length)
        val read = input.read(pending, pendingLength, length)
        if (read == C.RESULT_END_OF_INPUT) {
            if (allowEndOfInput) return C.RESULT_END_OF_INPUT
            throw EOFException()
        }
        pendingLength += read
        return read
    }

    override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
        ensureCapacity(pendingLength + length)
        data.readBytes(pending, pendingLength, length)
        pendingLength += length
    }

    override fun sampleMetadata(
        timeUs: Long,
        flags: Int,
        size: Int,
        offset: Int,
        cryptoData: TrackOutput.CryptoData?,
    ) {
        // offset 是这个样本最后一个字节之后又写进来的字节数（同一个块里的后续样本）
        val end = pendingLength - offset
        val start = end - size
        if (start < 0 || offset < 0) {
            // 解析器给的位置和收到的数据对不上：全部原样交出，由下游按原来的方式处理
            forwardToDelegate(pending, 0, pendingLength)
            pendingLength = 0
            delegate.sampleMetadata(timeUs, flags, size, offset, cryptoData)
            return
        }
        val inflatedSize = inflate(start, size)
        if (inflatedSize >= 0) {
            forwardToDelegate(inflated, 0, inflatedSize)
            delegate.sampleMetadata(timeUs, flags, inflatedSize, 0, cryptoData)
        } else {
            if (!reportedFailure) {
                reportedFailure = true
                onNotZlib()
            }
            forwardToDelegate(pending, start, end)
            delegate.sampleMetadata(timeUs, flags, size, 0, cryptoData)
        }
        // 这个样本和它前面的数据都用完了，只留下后面属于下一个样本的字节
        System.arraycopy(pending, end, pending, 0, offset)
        pendingLength = offset
    }

    /** 解压 pending 里 [start] 开始的 [size] 个字节到 [inflated]，返回解压后的长度；不是完整的 zlib 数据时返回 -1。 */
    private fun inflate(start: Int, size: Int): Int {
        inflater.reset()
        inflater.setInput(pending, start, size)
        var total = 0
        try {
            while (!inflater.finished()) {
                if (total == inflated.size) {
                    if (inflated.size >= MAX_SAMPLE_SIZE) return -1
                    inflated = inflated.copyOf(minOf(inflated.size * 2, MAX_SAMPLE_SIZE))
                }
                val count = inflater.inflate(inflated, total, inflated.size - total)
                total += count
                // 数据不完整：既没解完，也没有更多输入了
                if (count == 0 && (inflater.needsInput() || inflater.needsDictionary())) return -1
            }
        } catch (_: DataFormatException) {
            return -1
        }
        return total
    }

    /** 下游一次不一定读完，读到全部交出为止。 */
    private fun forwardToDelegate(data: ByteArray, start: Int, end: Int) {
        forward.reset(data, start, end)
        var remaining = end - start
        while (remaining > 0) remaining -= delegate.sampleData(forward, remaining, false)
    }

    private fun ensureCapacity(capacity: Int) {
        if (capacity > pending.size) {
            pending = pending.copyOf(maxOf(capacity, pending.size * 2))
        }
    }

    /** 从数组的一段里读数据。不用 ParsableByteArray，免得在 JVM 单元测试里初始化失败。 */
    private class ArrayReader : DataReader {
        private var data = ByteArray(0)
        private var position = 0
        private var end = 0

        fun reset(data: ByteArray, start: Int, end: Int) {
            this.data = data
            position = start
            this.end = end
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (position == end) return C.RESULT_END_OF_INPUT
            val count = minOf(length, end - position)
            data.copyInto(buffer, offset, position, position + count)
            position += count
            return count
        }
    }

    private companion object {
        const val INITIAL_CAPACITY = 64 * 1024

        // 一张全屏 PGS 字幕解压后也只有几百 KB，超过这个数就当作坏数据
        const val MAX_SAMPLE_SIZE = 16 * 1024 * 1024
    }
}

/** 给要解压的轨道换上 [ZlibTrackOutput]，顺便记下 [onSeekMap]。 */
internal class ZlibExtractorOutput(
    val delegate: ExtractorOutput,
    private val zlibTracks: Set<Int>,
    private val onSeekMap: (SeekMap) -> Unit,
) : ExtractorOutput by delegate {
    override fun seekMap(seekMap: SeekMap) {
        onSeekMap(seekMap)
        delegate.seekMap(seekMap)
    }

    override fun track(id: Int, type: Int): TrackOutput {
        val output = delegate.track(id, type)
        if (id !in zlibTracks) return output
        return ZlibTrackOutput(output) {
            Log.w("ZlibTrackOutput", "Track $id: a sample is not zlib data, passing it through unchanged")
        }
    }
}
