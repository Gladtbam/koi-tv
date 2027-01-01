package io.github.gladtbam.koi.player.engine

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * 存放下载到的视频的临时文件，分成 [slots] 个格子，每个 [slotBytes]。
 *
 * 打开后马上从文件夹里删掉：关掉以后系统就收回空间，应用被强行结束时也不会留下几 GB 的文件。
 * 不用 FileChannel：加载线程随时会被中断，中断时它会把整个文件关掉。
 */
internal class BufferStorage(
    directory: File,
    val slots: Int,
    val slotBytes: Int = SLOT_BYTES,
    /** 放在 U 盘或存储卡上，不用给系统留地方。 */
    private val removable: Boolean = false,
    /** 存储空间还能用多少字节。 */
    private val availableBytes: () -> Long,
) : Closeable {
    private val file = TemporaryFiles.create(directory)
    private val writer: RandomAccessFile
    private val reader: RandomAccessFile

    init {
        try {
            writer = RandomAccessFile(file, "rw")
            reader = RandomAccessFile(file, "r")
        } catch (e: IOException) {
            TemporaryFiles.delete(file)
            throw e
        }
        // 打开以后马上删，Koi 中途被结束也不会留在那里。U 盘上不行：系统隔了一层 FUSE，删掉的文件再写会出错
        if (!removable) TemporaryFiles.delete(file)
    }

    /** 播放途中别的应用也在用存储空间，剩得太少时不再占更多。 */
    fun hasRoom(): Boolean = availableBytes() >= reserved(removable) + slotBytes

    fun write(slot: Int, at: Int, bytes: ByteArray, count: Int): Unit = synchronized(writer) {
        writer.seek(slot.toLong() * slotBytes + at)
        writer.write(bytes, 0, count)
    }

    fun read(slot: Int, at: Int, bytes: ByteArray, offset: Int, count: Int): Unit = synchronized(reader) {
        reader.seek(slot.toLong() * slotBytes + at)
        reader.readFully(bytes, offset, count)
    }

    override fun close() {
        synchronized(writer) { writer.close() }
        synchronized(reader) { reader.close() }
        if (removable) TemporaryFiles.delete(file)
    }

    companion object {
        private const val MIB = 1024L * 1024
        const val SLOT_BYTES = 4 * 1024 * 1024

        /** 给系统和别的应用留着，系统在剩几百 MB 时就会报存储空间不足。 */
        private const val RESERVED_BYTES = 1024 * MIB

        /** FAT32 的 U 盘上，一个文件放不下整整 4 GB。 */
        private const val MAX_BYTES = 4096 * MIB - SLOT_BYTES

        /** 比这还少就不值得了，和内存里的差不多。 */
        private const val MIN_BYTES = 256 * MIB

        /** U 盘上只留一点余地。 */
        private const val REMOVABLE_RESERVED_BYTES = 32 * MIB

        private fun reserved(removable: Boolean): Long = if (removable) REMOVABLE_RESERVED_BYTES else RESERVED_BYTES

        /**
         * 还有 [availableBytes] 可用时拿多少来缓冲，最多 4 GB，太少时返回 0。自带的存储空间先留出 1 GB，只用剩下的一半；
         * U 盘和存储卡（[removable]）别的应用很少用，能用的都用。
         */
        fun capacity(availableBytes: Long, removable: Boolean = false): Long {
            val free = availableBytes - reserved(removable)
            return minOf(if (removable) free else free / 2, MAX_BYTES).takeIf { it >= MIN_BYTES } ?: 0
        }
    }
}

/** U 盘上的临时文件。播放中拔掉时来不及删，留在盘上，下次用这个盘时清掉。 */
internal object TemporaryFiles {
    private val inUse = mutableSetOf<File>()

    @Synchronized
    fun create(directory: File): File {
        directory.mkdirs()
        directory.listFiles().orEmpty().filter { it !in inUse }.forEach(File::delete)
        return File.createTempFile("video", null, directory).also { inUse += it }
    }

    @Synchronized
    fun delete(file: File) {
        file.delete()
        inUse -= file
    }
}
