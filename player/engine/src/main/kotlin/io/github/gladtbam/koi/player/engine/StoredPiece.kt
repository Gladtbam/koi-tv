package io.github.gladtbam.koi.player.engine

import java.io.IOException

/** [DiskBuffer] 里存着的视频从 [start] 起的一段。 */
internal class StoredPiece(val start: Long, val slot: Int) {
    var filled = 0
    var writing = true
    var readers = 0
    val end: Long get() = start + filled
}

/** [DiskBuffer] 存满了，先断开下载。 */
internal class OutOfRoomException : IOException()

/** 存储空间读写出错，不能再往里存。 */
internal class StorageException(cause: IOException) : IOException(cause)
