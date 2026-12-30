package io.github.gladtbam.koi.player.engine

import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.ParserException
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SniffFailure
import java.io.EOFException

/**
 * 有些 MKV 开头的目录（SeekHead）没列跳转索引（Cues），只说文件末尾还有一个 SeekHead，索引列在那里。
 * 写文件时先在开头留一小块地方，内容变多放不下时就会这样，规范允许。
 *
 * Media3 不看第二个 SeekHead，当作没有索引：能播，但跳到哪里都从头开始，接着上次的位置播也一样。
 *
 * 这里记下开头的 SeekHead 列了什么，由 [KoiMatroskaExtractor] 边读边告诉；真正跟过去读的是 [NestedSeekHeadExtractor]。
 */
internal class NestedSeekHead {

    /** SeekHead 里的位置都从这里算起。 */
    var segmentPosition = C.INDEX_UNSET.toLong()
        private set

    /** 要跟过去读的第二个 SeekHead 在文件里的位置；不需要时是 [C.INDEX_UNSET]。 */
    var position = C.INDEX_UNSET.toLong()
        private set

    private var cuesListed = false
    private var other = C.INDEX_UNSET.toLong()
    private var entryId = 0
    private var entryPosition = C.INDEX_UNSET.toLong()

    fun startSegment(contentPosition: Long) {
        segmentPosition = contentPosition
    }

    fun startEntry() {
        entryId = 0
        entryPosition = C.INDEX_UNSET.toLong()
    }

    fun entryId(id: Int) {
        entryId = id
    }

    fun entryPosition(value: Long) {
        entryPosition = value
    }

    fun endEntry() {
        if (entryPosition == C.INDEX_UNSET.toLong()) return
        when (entryId) {
            MatroskaIds.CUES -> cuesListed = true
            MatroskaIds.SEEK_HEAD -> other = segmentPosition + entryPosition
        }
    }

    /**
     * 一个 SeekHead 读完了，返回要不要跟到 [position] 去。文件长度 [fileLength] 不知道（多半也不能跳着读），
     * 或者位置超出了文件（没下载完整）时不跟，免得原来能播的文件反而播不了。
     */
    fun endSeekHead(fileLength: Long): Boolean {
        val follow =
            !cuesListed && fileLength != C.LENGTH_UNSET.toLong() && other in segmentPosition + 1 until fileLength
        position = if (follow) other else C.INDEX_UNSET.toLong()
        return follow
    }

    companion object {
        /** 正常的 SeekHead 只有几十到几百字节。 */
        private const val MAX_SEEK_HEAD_BYTES = 64 * 1024
        private const val MAX_HEADER_BYTES = 12

        /**
         * 从 [input] 现在的位置读一个 SeekHead，返回里面列的 Cues 的位置（从 Segment 算起）。
         * 不是 SeekHead、读不懂或没列 Cues 时返回 null。只预读，不移动 [input]，网络出错后可以重来。
         */
        fun readCuesPosition(input: ExtractorInput): Long? {
            val available = input.length - input.position
            if (available < MAX_HEADER_BYTES) return null
            input.resetPeekPosition()
            try {
                val header = ByteArray(MAX_HEADER_BYTES)
                input.peekFully(header, 0, header.size)
                val seekHead = EbmlElements(header).next(allowTruncated = true) ?: return null
                val end = seekHead.start + seekHead.size
                if (seekHead.id != MatroskaIds.SEEK_HEAD || seekHead.size > MAX_SEEK_HEAD_BYTES ||
                    end > available
                ) {
                    return null
                }
                val bytes = ByteArray(end.toInt())
                input.resetPeekPosition()
                input.peekFully(bytes, 0, bytes.size)
                return cuesPosition(bytes.copyOfRange(seekHead.start, bytes.size))
            } catch (_: EOFException) {
                return null
            } finally {
                input.resetPeekPosition()
            }
        }

        /** [content] 是 SeekHead 的内容。 */
        fun cuesPosition(content: ByteArray): Long? {
            val entries = EbmlElements(content)
            while (true) {
                val entry = entries.next() ?: return null
                if (entry.id != MatroskaIds.SEEK) continue
                var id = 0L
                var position: Long? = null
                val fields = EbmlElements(content, entry.start, entry.start + entry.size.toInt())
                while (true) {
                    val field = fields.next() ?: break
                    when (field.id) {
                        MatroskaIds.SEEK_ID -> id = fields.integer(field)
                        MatroskaIds.SEEK_POSITION -> position = fields.integer(field)
                    }
                }
                if (id == MatroskaIds.CUES.toLong() && position != null) return position
            }
        }
    }
}

/** 用到的 Matroska 元素 ID，和 MatroskaExtractor 里的一致。 */
internal object MatroskaIds {
    const val EBML = 0x1A45DFA3
    const val SEGMENT = 0x18538067
    const val SEEK_HEAD = 0x114D9B74
    const val SEEK = 0x4DBB
    const val SEEK_ID = 0x53AB
    const val SEEK_POSITION = 0x53AC
    const val CUES = 0x1C53BB6B
    const val CLUSTER = 0x1F43B675
    const val TIMECODE_SCALE = 0x2AD7B1
    const val CUE_POINT = 0xBB
    const val CUE_TIME = 0xB3
    const val CUE_TRACK_POSITIONS = 0xB7
    const val CUE_TRACK = 0xF7
    const val CUE_CLUSTER_POSITION = 0xF1
    const val CUE_RELATIVE_POSITION = 0xF0
    const val CUE_DURATION = 0xB2
    const val CLUSTER_TIME = 0xE7
    const val SIMPLE_BLOCK = 0xA3
    const val BLOCK_GROUP = 0xA0
    const val BLOCK = 0xA1
    const val BLOCK_DURATION = 0x9B
}

/** 依次读 [data] 里从 [position] 到 [end] 的 EBML 元素。 */
internal class EbmlElements(private val data: ByteArray, position: Int = 0, private val end: Int = data.size) {

    /** 读到哪里了。 */
    var position: Int = position
        private set

    /** 内容从 [start] 开始，长 [size] 字节。 */
    class Element(val id: Int, val start: Int, val size: Long)

    /** 没有下一个，或者数据不对时返回 null。[allowTruncated] 为 true 时内容可以不在 [data] 里。 */
    fun next(allowTruncated: Boolean = false): Element? {
        val id = varint(maxBytes = 4, keepMarker = true) ?: return null
        val size = varint(maxBytes = 8, keepMarker = false) ?: return null
        val start = position
        if (size > end - start) {
            if (!allowTruncated) return null
            position = end
        } else {
            position = start + size.toInt()
        }
        return Element(id.toInt(), start, size)
    }

    fun integer(element: Element): Long {
        var value = 0L
        for (index in element.start until element.start + element.size.toInt()) {
            value =
                value shl 8 or (data[index].toLong() and 0xFF)
        }
        return value
    }

    /** 读一个变长整数，比如 Block 开头的轨道号；数据不够时返回 null。 */
    fun number(): Long? = varint(maxBytes = 8, keepMarker = false)

    /** 变长整数：第一个字节开头有几个 0，后面就还有几个字节。 */
    private fun varint(maxBytes: Int, keepMarker: Boolean): Long? {
        if (position >= end) return null
        val first = data[position].toInt() and 0xFF
        val length = Integer.numberOfLeadingZeros(first) - 23
        if (length > maxBytes || length > end - position) return null
        var value = if (keepMarker) first.toLong() else (first and (0xFF shr length)).toLong()
        for (index in position + 1 until position + length) value = value shl 8 or (data[index].toLong() and 0xFF)
        position += length
        return value
    }
}

/**
 * 包在 [KoiMatroskaExtractor] 外面，处理索引列在第二个 SeekHead 里的 MKV（见 [NestedSeekHead]）。
 *
 * 开头的 SeekHead 没列 Cues、只指了另一个 SeekHead 时，[KoiMatroskaExtractor] 告诉 Media3 Cues 就在那里。
 * Media3 读到第一段画面时跳过去，这时先不交给它，读出真正的 Cues 在哪，再跳一次；读完 Cues，Media3 自己跳回来接着播。
 * 所以只有这种文件在开始播放时多两次很小的请求（找不到 Cues 时再重新打开一次），其他文件什么都不变。
 *
 * @param onCuesNotFound 第二个 SeekHead 里也找不到 Cues，让 Media3 按没有索引处理。
 */
internal class NestedSeekHeadExtractor(
    private val delegate: Extractor,
    private val nested: NestedSeekHead,
    private val onCuesNotFound: () -> Unit,
) : Extractor by delegate {

    /** Media3 要跳到第二个 SeekHead，下一次读时从那里开始。 */
    private var following = false

    /** 跳过去之前读到的位置。 */
    private var resumePosition = 0L

    /** 打开文件或者跳转以后，自己换过几次位置。 */
    private var jumps = 0

    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
        if (following && input.position == nested.position) {
            val cues = NestedSeekHead.readCuesPosition(input)
                ?.let { it + nested.segmentPosition }
                ?.takeIf { it > nested.segmentPosition && it < input.length && it != nested.position }
            if (cues != null) {
                Log.i(TAG, "Cues are listed in a second SeekHead")
                seekPosition.position = cues
            } else {
                Log.w(TAG, "The second SeekHead does not list any Cues, the file is not seekable")
                onCuesNotFound()
                seekPosition.position = resumePosition
            }
            following = false
            return Extractor.RESULT_SEEK
        }
        val result = delegate.read(input, seekPosition)
        if (result != Extractor.RESULT_SEEK) return result
        if (seekPosition.position == nested.position) {
            following = true
            resumePosition = input.position
        }
        checkJumps(input, seekPosition)
        return result
    }

    /**
     * 正常的文件去读一次索引就回来。索引的位置写坏了时，Media3 每次跳过去都没读到，读到第一段画面又跳过去，
     * 一直转圈，还不停地向服务器发请求。跳得太多就当作没有索引，从这里接着读；还在跳就当作文件坏了。
     */
    private fun checkJumps(input: ExtractorInput, seekPosition: PositionHolder) {
        jumps++
        if (jumps == MAX_JUMPS) {
            Log.w(TAG, "The file keeps jumping back to look for its Cues, the file is not seekable")
            following = false
            onCuesNotFound()
            seekPosition.position = input.position
        } else if (jumps > 2 * MAX_JUMPS) {
            throw ParserException.createForMalformedContainer("The file keeps jumping back", null)
        }
    }

    override fun seek(position: Long, timeUs: Long) {
        following = false
        jumps = 0
        delegate.seek(position, timeUs)
    }

    // Kotlin 的委托不包括 Java 接口的默认方法
    override fun getSniffFailureDetails(): List<SniffFailure> = delegate.sniffFailureDetails

    override fun getUnderlyingImplementation(): Extractor = delegate.underlyingImplementation

    private companion object {
        const val TAG = "NestedSeekHeadExtractor"
        const val MAX_JUMPS = 8
    }
}
