package io.github.gladtbam.koi.player.engine

import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.ParserException
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.text.SubtitleExtractor
import androidx.media3.extractor.text.SubtitleParser
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.extractor.AssMatroskaExtractor
import java.nio.ByteBuffer

/**
 * libass-android 的 MKV 解析器（ASS 字幕和附件字体交给 libass），再加上 zlib 压缩的图形字幕。
 *
 * Matroska 的 ContentCompression 不写算法时默认是 zlib。mkvmerge 默认这样压缩 PGS 字幕，测试服务器上
 * 每部剧抽一集，五分之一的 PGS 字幕是这样。Media3 只支持"头部剥离"：没写算法时把压缩数据原样交给
 * 字幕解析器，结果不显示；明确写了 zlib 时直接报错，整个文件都播不了。
 *
 * 这里只处理图形字幕（PGS、VobSub、DVB）：Media3 原样转发它们的样本，解压后再交给字幕解析器就行。
 * 文字字幕、音视频在读取时会被 Media3 改写（加时间头、转换 NAL 长度等），压缩了也没法在外面解，
 * 保持 Media3 原来的处理。
 *
 * 也用来读外挂的 MKS 字幕，这时 [externalSubtitle] 是这条外挂字幕预先声明的轨道格式，见 [ExternalSubtitleOutput]。
 *
 * 附件字体由这里读出来交给 [fonts]（和父类的判断一样），不走父类：[PlaybackFonts] 要留下它们，换播放器时用。
 *
 * 给了 [earlierLines] 时，把索引里列的字幕告诉它，再把它单独读来的几句和边播边读的一起交给播放器。
 *
 * 给了 [nestedSeekHead] 时，跳转索引列在文件末尾第二个 SeekHead 里的文件也能跳转，外面要包一层 [NestedSeekHeadExtractor]。
 */
internal class KoiMatroskaExtractor(
    subtitleParserFactory: SubtitleParser.Factory,
    assHandler: AssHandler,
    private val fonts: PlaybackFonts,
    private val externalSubtitle: Format? = null,
    private val nestedSeekHead: NestedSeekHead? = null,
    private val earlierLines: EarlierLines? = null,
) : AssMatroskaExtractor(subtitleParserFactory, assHandler) {

    private var attachmentName: String? = null
    private var attachmentMime: String? = null
    private var attachmentData: ByteArray? = null

    /** 读 SeekHead 时文件的长度，不知道时是 [C.LENGTH_UNSET]。 */
    private var fileLength = C.LENGTH_UNSET.toLong()

    private val cues = earlierLines?.let { SubtitleCueReader(it::onIndex) }

    /** 正在读的 Cluster 的时间，还没读到时为 null。 */
    private var clusterTime: Long? = null

    /** 要解压的轨道号。 */
    private val zlibTracks = HashSet<Int>()

    /** 当前 TrackEntry 是否用 zlib 压缩。 */
    private var currentTrackZlib = false

    /** 当前 TrackEntry 明确写了算法 0（zlib）；Media3 遇到它会报错，交给它之前要先判断。 */
    private var currentTrackExplicitZlib = false

    override fun startMasterElement(id: Int, contentPosition: Long, contentSize: Long) {
        // 父类在 EBML 头这里把输出换成 libass 的包装，要在它外面再包一层。跳回文件开头时会再读一次 EBML 头，
        // 先拆掉自己这层，父类才认得出它已经包过，不会重复包装
        if (id == ID_EBML) unwrapOutput()
        if (id == ID_ATTACHED_FILE) {
            clearAttachment()
            return
        }
        cues?.start(id, contentPosition)
        // 上一个 Block 读完了，下一个还没开始
        if (id == MatroskaIds.BLOCK_GROUP) clusterTime?.let(::addEarlierLines)
        super.startMasterElement(id, contentPosition, contentSize)
        when (id) {
            ID_EBML -> wrapOutput()
            ID_TRACK_ENTRY -> {
                currentTrackZlib = false
                currentTrackExplicitZlib = false
            }
            // 不写算法时默认 zlib；写了别的算法会在 integerElement 里改回来
            ID_CONTENT_COMPRESSION -> currentTrackZlib = true
            MatroskaIds.SEGMENT -> nestedSeekHead?.startSegment(contentPosition)
            MatroskaIds.SEEK -> nestedSeekHead?.startEntry()
        }
    }

    override fun getElementType(id: Int): Int =
        if (id == MatroskaIds.CUE_DURATION) super.getElementType(MatroskaIds.CUE_TIME) else super.getElementType(id)

    override fun seek(position: Long, timeUs: Long) {
        super.seek(position, timeUs)
        clusterTime = null
        earlierLines?.onRestarted(timeUs)
    }

    /**
     * 单独读来的几句，当作文件里正好写在这里交给 Media3，后面的解析、解压和计时都和平常一样。
     * 只能在两个 Block 之间调用，[clusterTime] 是正在读的这个 Cluster 的时间，交完要换回来。
     */
    private fun addEarlierLines(clusterTime: Long) {
        var line = earlierLines?.take() ?: return
        while (true) {
            super.integerElement(MatroskaIds.CLUSTER_TIME, line.clusterTime)
            val input = DefaultExtractorInput(ByteArrayDataReader(line.block), 0, line.block.size.toLong())
            if (line.simple) {
                super.binaryElement(MatroskaIds.SIMPLE_BLOCK, line.block.size, input)
            } else {
                super.startMasterElement(MatroskaIds.BLOCK_GROUP, 0, 0)
                super.binaryElement(MatroskaIds.BLOCK, line.block.size, input)
                line.duration?.let { super.integerElement(MatroskaIds.BLOCK_DURATION, it) }
                super.endMasterElement(MatroskaIds.BLOCK_GROUP)
            }
            line = earlierLines.take() ?: break
        }
        super.integerElement(MatroskaIds.CLUSTER_TIME, clusterTime)
    }

    override fun integerElement(id: Int, value: Long) {
        if (id == ID_CONTENT_COMPRESSION_ALGORITHM) {
            if (value == ALGORITHM_ZLIB) {
                currentTrackZlib = true
                currentTrackExplicitZlib = true
                return
            }
            currentTrackZlib = false
        }
        if (id == MatroskaIds.SEEK_POSITION) nestedSeekHead?.entryPosition(value)
        cues?.integer(id, value)
        // Media3 不认识，只给自己看
        if (id == MatroskaIds.CUE_DURATION) return
        if (id == MatroskaIds.CLUSTER_TIME) {
            clusterTime = value
            addEarlierLines(value)
        }
        super.integerElement(id, value)
    }

    override fun stringElement(id: Int, value: String) {
        when (id) {
            ID_FILE_NAME -> attachmentName = value
            ID_FILE_MIME_TYPE -> attachmentMime = value
            else -> super.stringElement(id, value)
        }
    }

    override fun binaryElement(id: Int, contentSize: Int, input: ExtractorInput) {
        if (id == MatroskaIds.SEEK_ID && nestedSeekHead != null && contentSize in 1..Int.SIZE_BYTES) {
            // 只预读，内容还要留给 Media3
            val bytes = ByteArray(contentSize)
            input.peekFully(bytes, 0, contentSize)
            input.resetPeekPosition()
            nestedSeekHead.entryId(bytes.fold(0) { value, byte -> value shl 8 or (byte.toInt() and 0xFF) })
            fileLength = input.length
        }
        if (id != ID_FILE_DATA) {
            super.binaryElement(id, contentSize, input)
            return
        }
        attachmentData = if (isWantedAttachment(contentSize)) readAttachment(contentSize, input) else null
        if (attachmentData == null) input.skipFully(contentSize)
    }

    override fun endMasterElement(id: Int) {
        cues?.end(id)
        if (id == ID_ATTACHED_FILE) {
            addAttachmentIfFont()
            return
        }
        if (id == ID_TRACK_ENTRY && cues != null) {
            val track = getCurrentTrack(id)
            if (track.codecId.orEmpty().startsWith("S_")) cues.tracks += track.number
        }
        if (id == ID_TRACK_ENTRY && currentTrackZlib) {
            val track = getCurrentTrack(id)
            if (track.codecId in BITMAP_SUBTITLE_CODECS) {
                zlibTracks += track.number
            } else if (currentTrackExplicitZlib) {
                // 和 Media3 原来一样报错
                throw ParserException.createForMalformedContainer("ContentCompAlgo 0 not supported", null)
            } else {
                Log.w(TAG, "Track ${track.number} (${track.codecId}) is zlib compressed, which is not supported")
            }
        }
        super.endMasterElement(id)
        if (nestedSeekHead == null) return
        when (id) {
            MatroskaIds.SEEK -> nestedSeekHead.endEntry()
            MatroskaIds.SEEK_HEAD -> if (nestedSeekHead.endSeekHead(fileLength)) {
                declareCuesAtNestedSeekHead(nestedSeekHead)
            }
        }
    }

    /** 照着 SeekHead 里的一项告诉 Media3：Cues 在第二个 SeekHead 那里。见 [NestedSeekHeadExtractor]。 */
    private fun declareCuesAtNestedSeekHead(nested: NestedSeekHead) {
        val cuesId = ByteBuffer.allocate(Int.SIZE_BYTES).putInt(MatroskaIds.CUES).array()
        super.startMasterElement(MatroskaIds.SEEK, nested.segmentPosition, 0)
        super.binaryElement(
            MatroskaIds.SEEK_ID,
            cuesId.size,
            DefaultExtractorInput(ByteArrayDataReader(cuesId), 0, cuesId.size.toLong()),
        )
        super.integerElement(MatroskaIds.SEEK_POSITION, nested.position - nested.segmentPosition)
        super.endMasterElement(MatroskaIds.SEEK)
    }

    /** 当作读到了一个空的 Cues：Media3 按没有索引处理，照常播放，不能跳转。 */
    private fun declareNoCues() {
        super.startMasterElement(MatroskaIds.CUES, 0, 0)
        super.endMasterElement(MatroskaIds.CUES)
    }

    private class ByteArrayDataReader(private val bytes: ByteArray) : DataReader {
        private var position = 0

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (position == bytes.size) return C.RESULT_END_OF_INPUT
            val count = minOf(length, bytes.size - position)
            bytes.copyInto(buffer, offset, position, position + count)
            position += count
            return count
        }
    }

    /** 封面图、说明文件这些不用读进内存。名字和类型一般写在内容前面；写在后面时先读进来再看。 */
    private fun isWantedAttachment(size: Int): Boolean {
        if (size > SubtitleFontLoader.MAX_FONT_BYTES) return false
        val name = attachmentName ?: return true
        val mime = attachmentMime ?: return true
        return isFont(name, mime)
    }

    private fun readAttachment(size: Int, input: ExtractorInput): ByteArray? {
        val data = try {
            ByteArray(size)
        } catch (e: OutOfMemoryError) {
            Log.w(TAG, "Not enough memory for a $size byte attachment, skipped", e)
            return null
        }
        input.readFully(data, 0, size)
        return data
    }

    /** 按 Matroska 规范认字体，和 libass-android 一样：看 MIME 类型，泛泛的二进制类型再看扩展名。 */
    private fun isFont(name: String, mime: String): Boolean = mime in fontMimeTypes ||
        (mime == "application/octet-stream" && fontExtensions.any { name.lowercase().endsWith(it) })

    private fun addAttachmentIfFont() {
        val name = attachmentName
        val mime = attachmentMime
        val data = attachmentData
        clearAttachment()
        if (name == null || mime == null || data == null) {
            return
        }
        if (isFont(name, mime)) fonts.add(name, data)
    }

    private fun clearAttachment() {
        attachmentName = null
        attachmentMime = null
        attachmentData = null
    }

    private fun wrapOutput() {
        val field = AssMatroskaExtractor.extractorOutput
        var output = field.get(this) as ExtractorOutput
        if (output is ZlibExtractorOutput) return
        // 外挂字幕的轨道换成预先声明的那条，要包在 libass 那层外面：libass 按轨道 ID 认字幕轨，得看到换过的 ID
        externalSubtitle?.let { declared ->
            Log.i(TAG, "External subtitle ${declared.id} is Matroska")
            output = ExternalSubtitleOutput(output, SubtitleExtractor.TRACK_ID, declared)
        }
        field.set(this, ZlibExtractorOutput(output, zlibTracks) { earlierLines?.onSeekMap(it) })
    }

    private fun unwrapOutput() {
        val field = AssMatroskaExtractor.extractorOutput
        var output = field.get(this)
        if (output is ZlibExtractorOutput) output = output.delegate
        if (output is ExternalSubtitleOutput) output = output.delegate
        field.set(this, output)
    }

    /** 给要解压的轨道换上 [ZlibTrackOutput]，顺便记下 [onSeekMap]。 */
    private class ZlibExtractorOutput(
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
                Log.w(TAG, "Track $id: a sample is not zlib data, passing it through unchanged")
            }
        }
    }

    companion object {
        private const val TAG = "KoiMatroskaExtractor"

        // Matroska 元素 ID，和 MatroskaExtractor 里的一致
        private const val ID_EBML = 0x1A45DFA3
        private const val ID_TRACK_ENTRY = 0xAE
        private const val ID_CONTENT_COMPRESSION = 0x5034
        private const val ID_CONTENT_COMPRESSION_ALGORITHM = 0x4254
        private const val ALGORITHM_ZLIB = 0L

        private val BITMAP_SUBTITLE_CODECS = setOf("S_HDMV/PGS", "S_VOBSUB", "S_DVBSUB")

        /** 和 libass-android 的 withAssMkvSupport 一样，只是把 MKV 解析器换成 [KoiMatroskaExtractor]。 */
        fun extractorsFactory(
            subtitleParserFactory: SubtitleParser.Factory,
            assHandler: AssHandler,
            fonts: PlaybackFonts,
            earlierLines: EarlierLines? = null,
        ): ExtractorsFactory {
            val defaults = DefaultExtractorsFactory()
            return ExtractorsFactory {
                defaults.createExtractors().also { extractors ->
                    // 顺序不能变：Media3 按这个顺序试探文件格式
                    for (index in extractors.indices) {
                        if (extractors[index] is MatroskaExtractor) {
                            val nested = NestedSeekHead()
                            val matroska =
                                KoiMatroskaExtractor(
                                    subtitleParserFactory,
                                    assHandler,
                                    fonts,
                                    nestedSeekHead = nested,
                                    earlierLines = earlierLines,
                                )
                            extractors[index] = NestedSeekHeadExtractor(matroska, nested, matroska::declareNoCues)
                        }
                    }
                }
            }
        }
    }
}
