package io.github.gladtbam.koi.core.data.subtitles

import android.content.Context
import android.net.Uri
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.gladtbam.koi.core.data.fonts.ImportedFonts
import io.github.gladtbam.koi.core.model.ExternalSubtitle
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.SubtitleTrack
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.CheckedInputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** 字幕加给哪一集（或哪部电影）。 */
data class SubtitleItem(val serverId: String, val itemId: String)

/** 从手机或电脑传来的一条字幕，只存在这台电视上。[id] 在同一集里不重复。 */
data class LocalSubtitle(val id: Int, val name: String, val format: String, val file: File) {

    /** 在版本的字幕里的序号。服务器的序号不会是负数，不会和它的重复。 */
    val trackIndex: Int get() = LocalSubtitles.INDEX_BASE - id

    val sizeBytes: Long get() = file.length()

    fun toTrack(): SubtitleTrack = SubtitleTrack(
        index = trackIndex,
        codec = if (format == "sup") "pgssub" else format,
        language = null,
        title = name,
        isDefault = false,
        isForced = false,
        isExternal = true,
        isHearingImpaired = false,
    )

    fun toExternal(): ExternalSubtitle = ExternalSubtitle(
        index = trackIndex,
        url = Uri.fromFile(file).toString(),
        format = format,
        language = null,
        title = name,
    )
}

/** 一集里传来的字幕；[selectedId] 是上次播放时用的那条，用的是片子自己的字幕时为 null。 */
data class ItemSubtitles(val files: List<LocalSubtitle>, val selectedId: Int?) {
    val selected: LocalSubtitle? get() = files.firstOrNull { it.id == selectedId }

    companion object {
        val EMPTY = ItemSubtitles(emptyList(), null)
    }
}

/** 收不了的原因。 */
enum class SubtitleRejection {
    /** 不是 ASS、SRT、VTT 或 SUP。 */
    NOT_A_SUBTITLE,
    TOO_LARGE,

    /** 设备存储空间不够。 */
    NO_SPACE,

    /** 读写出错。 */
    FAILED,
}

sealed interface SubtitleImport {
    data class Added(val subtitle: LocalSubtitle) : SubtitleImport

    data class Rejected(val name: String, val reason: SubtitleRejection) : SubtitleImport
}

/** 版本里加上传来的字幕，原来加过的去掉。 */
fun MediaVersion.withLocalSubtitles(subtitles: List<LocalSubtitle>): MediaVersion = copy(
    subtitleTracks = subtitleTracks.filterNot { LocalSubtitles.isLocal(it.index) } + subtitles.map { it.toTrack() },
)

/**
 * 从手机或电脑传来的字幕，按集存在应用私有目录里，不传给服务器。
 *
 * 每集一个文件夹（名字是服务器和条目 ID 的哈希），里面是字幕文件和一个清单。文字字幕都转成 UTF-8 再存。
 * 不带 suspend 的在后台线程调用。
 */
@Singleton
class LocalSubtitles(
    private val root: File,
    /** 还能写多少字节。 */
    private val freeBytes: (File) -> Long = File::getUsableSpace,
    /** 带 suspend 的几个在这里读写文件。 */
    private val io: CoroutineContext = Dispatchers.IO,
) {
    @Inject
    constructor(@ApplicationContext context: Context) :
        this(File(context.filesDir, "subtitles"), ImportedFonts.allocatableBytes(context))

    suspend fun load(item: SubtitleItem): ItemSubtitles = withContext(io) { of(item) }

    internal fun of(item: SubtitleItem): ItemSubtitles = synchronized(this) {
        val folder = folderOf(item)
        val stored = read(folder)
        ItemSubtitles(
            files = stored.files.map {
                LocalSubtitle(it.id, it.name, it.format, File(folder, it.fileName))
            }.filter { it.file.isFile },
            selectedId = stored.selectedId,
        )
    }

    /** 收下上传的 [file]（由调用方删除），[fileName] 是上传时的文件名。同一集里同名、同格式的换成新的。新加的就是接下来要用的。 */
    fun import(item: SubtitleItem, fileName: String, file: File): SubtitleImport = synchronized(this) {
        val uploaded = ImportedFonts.baseName(fileName)
        val name = uploaded.substringBeforeLast('.').ifBlank { uploaded }.take(MAX_NAME_CHARS)
        fun rejected(reason: SubtitleRejection) = SubtitleImport.Rejected(uploaded, reason)
        val folder = folderOf(item)
        var temp: File? = null
        try {
            val header = file.inputStream().use { input -> ByteArray(2).also { input.read(it) } }
            val sup = SubtitleText.isSup(header)
            if (file.length() > (if (sup) MAX_SUP_BYTES else MAX_TEXT_BYTES)) {
                return rejected(SubtitleRejection.TOO_LARGE)
            }
            folder.mkdirs()
            if (freeBytes(folder) < RESERVED_SPACE_BYTES + file.length()) return rejected(SubtitleRejection.NO_SPACE)
            // 先写到临时文件，写完再改名，写到一半断电不会留下坏的字幕
            val staged = File(folder, "incoming.tmp").also { temp = it }
            val encoding = if (sup) null else SubtitleText.detect(file)
            val format = if (sup) {
                "sup"
            } else {
                encoding?.head?.let(SubtitleText::formatOf) ?: return rejected(SubtitleRejection.NOT_A_SUBTITLE)
            }
            if (encoding != null) {
                SubtitleText.writeUtf8(file, encoding, staged)
            } else {
                file.copyTo(
                    staged,
                    overwrite = true,
                )
            }
            val stored = read(folder)
            // 每个序号都用上了，要先删掉一些
            if (stored.files.size >= MAX_ID) return rejected(SubtitleRejection.FAILED)
            val replaced = stored.files.filter { it.name == name && it.format == format }
            val entry =
                StoredSubtitle(
                    id = idFor(staged, stored.files.mapTo(mutableSetOf()) { it.id }),
                    name = name,
                    format = format,
                )
            val target = File(folder, entry.fileName)
            if (!staged.renameTo(target)) return rejected(SubtitleRejection.FAILED)
            write(folder, StoredSubtitles(files = stored.files - replaced.toSet() + entry, selectedId = entry.id))
            replaced.forEach { File(folder, it.fileName).delete() }
            return SubtitleImport.Added(LocalSubtitle(entry.id, entry.name, entry.format, target))
        } catch (e: IOException) {
            Log.w(TAG, "存不下字幕", e)
            return rejected(
                if (freeBytes(folder) < RESERVED_SPACE_BYTES) SubtitleRejection.NO_SPACE else SubtitleRejection.FAILED,
            )
        } finally {
            temp?.delete()
            deleteIfEmpty(folder)
        }
    }

    /**
     * 新加的字幕用哪个序号：按内容来，用过的往后找。对齐过的时间跟着序号记，删掉一条、再传同名的改好的，
     * 都从 1 开始数的话，原来的时间会用到新的上。
     */
    private fun idFor(file: File, used: Set<Int>): Int {
        // 整个文件都要算：ASS 的内嵌字体排在对白前面，只改时间的话开头几 MB 和长度都不变
        val hash = CRC32()
        CheckedInputStream(file.inputStream(), hash).use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (input.read(buffer) >= 0) Unit
        }
        var id = (hash.value % MAX_ID).toInt() + 1
        while (id in used) id = id % MAX_ID + 1
        return id
    }

    /** 记下这一集用的是哪条，[id] 为 null 表示用片子自己的字幕或者关了字幕。 */
    suspend fun select(item: SubtitleItem, id: Int?): Unit = locked {
        val folder = folderOf(item)
        val stored = read(folder)
        if (stored.selectedId != id && stored.files.isNotEmpty()) save(folder, stored.copy(selectedId = id))
    }

    suspend fun delete(item: SubtitleItem, id: Int): Unit = locked {
        val folder = folderOf(item)
        val stored = read(folder)
        val entry = stored.files.firstOrNull { it.id == id } ?: return@locked
        save(folder, StoredSubtitles(stored.files - entry, stored.selectedId.takeIf { it != id }))
        File(folder, entry.fileName).delete()
        deleteIfEmpty(folder)
    }

    /** 所有字幕一共占多少字节。 */
    suspend fun sizeBytes(): Long = locked {
        root.listFiles().orEmpty().flatMap { folder ->
            read(folder).files.map { File(folder, it.fileName) }
        }.sumOf { it.length() }
    }

    /** 全部删除。 */
    suspend fun clear(): Unit = locked {
        root.deleteRecursively()
    }

    private suspend fun <T> locked(block: () -> T): T =
        withContext(io) { synchronized(this@LocalSubtitles) { block() } }

    private fun folderOf(item: SubtitleItem): File {
        val digest = MessageDigest.getInstance("SHA-256").digest("${item.serverId}/${item.itemId}".toByteArray())
        return File(root, digest.take(FOLDER_NAME_BYTES).joinToString("") { "%02x".format(it) })
    }

    private fun read(folder: File): StoredSubtitles {
        val list = File(folder, LIST_NAME)
        if (!list.isFile) return StoredSubtitles()
        return try {
            json.decodeFromString(StoredSubtitles.serializer(), list.readText())
        } catch (e: IOException) {
            Log.w(TAG, "读不了字幕清单", e)
            StoredSubtitles()
        } catch (e: SerializationException) {
            Log.w(TAG, "字幕清单损坏", e)
            StoredSubtitles()
        }
    }

    private fun write(folder: File, stored: StoredSubtitles) {
        val temp = File(folder, "$LIST_NAME.tmp")
        temp.writeText(json.encodeToString(StoredSubtitles.serializer(), stored))
        if (!temp.renameTo(File(folder, LIST_NAME))) throw IOException("清单改名失败")
    }

    /** 只是记不下选择、清单里多一条已经删掉的，不影响播放。 */
    private fun save(folder: File, stored: StoredSubtitles) = try {
        write(folder, stored)
    } catch (e: IOException) {
        Log.w(TAG, "写不了字幕清单", e)
    }

    /** 一条字幕都没有的文件夹不留。 */
    private fun deleteIfEmpty(folder: File) {
        if (folder.isDirectory && read(folder).files.isEmpty()) folder.deleteRecursively()
    }

    companion object {
        private const val TAG = "LocalSubtitles"
        private const val LIST_NAME = "list.json"
        private const val FOLDER_NAME_BYTES = 16
        private const val MAX_NAME_CHARS = 200

        /** 带内嵌字体的 ASS 可以有十几 MB。不是 UTF-8 的要整个读进内存转编码，再大弱设备的内存不够。 */
        const val MAX_TEXT_BYTES = 24L * 1024 * 1024

        /** 图形字幕原样保存，一部电影一般几十 MB。 */
        const val MAX_SUP_BYTES = 256L * 1024 * 1024

        /** 存下后至少还要留这么多空间给系统和缓存。 */
        private const val RESERVED_SPACE_BYTES = 200L * 1024 * 1024

        /** 传来的字幕的序号从这里往下排，见 [LocalSubtitle.trackIndex]。 */
        internal const val INDEX_BASE = -100
        private const val INDEX_MIN = -999
        private const val MAX_ID = INDEX_BASE - INDEX_MIN

        /** 是不是传来的字幕的序号。-1000 以下留给只有播放器读到的轨道。 */
        fun isLocal(trackIndex: Int): Boolean = trackIndex in INDEX_MIN until INDEX_BASE

        /** 传来的字幕的序号对应的 [LocalSubtitle.id]。 */
        fun idOf(trackIndex: Int): Int = INDEX_BASE - trackIndex

        private val json = Json { ignoreUnknownKeys = true }
    }
}

/** 一集或一部影片的字幕清单，存在字幕旁边。 */
@Serializable
internal data class StoredSubtitles(val files: List<StoredSubtitle> = emptyList(), val selectedId: Int? = null)

@Serializable
internal data class StoredSubtitle(val id: Int, val name: String, val format: String) {
    val fileName: String get() = "$id.$format"
}
