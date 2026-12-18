package io.github.gladtbam.koi.player.engine

/**
 * 这次播放交给 libass 的字体：片子里的附件，或者服务器转码时单独下载的。
 *
 * 换播放方式时（切换画质、换成服务器转码）会新建播放器和 libass，字体要重新交一遍。libass 只在建渲染器时读字体，
 * 字幕要等字体都交进去才能开始读；重新下载时字体多就要等一两分钟，网速慢时更久。所以把交过的字体留着，
 * 换播放器时直接交给新的，只下载缺的。
 *
 * 留着的字体占内存，最多留 [MAX_KEPT_BYTES]，再多的不留，换播放器时重新下载。
 * 同一个文件名只留一份：回到文件开头时 MKV 的附件会再读一遍。
 */
class PlaybackFonts internal constructor(
    /** 交给 libass。 */
    private val addToLibass: (fileName: String, bytes: ByteArray) -> Unit,
    private val maxKeptBytes: Long = MAX_KEPT_BYTES,
) {
    private val kept = LinkedHashMap<String, LoadedFont>()
    private var keptBytes = 0L

    /** 交给 libass，没超过上限时留下。可能在不同的线程上同时调用。 */
    @Synchronized
    internal fun add(fileName: String, bytes: ByteArray) {
        addToLibass(fileName, bytes)
        if (fileName in kept || keptBytes + bytes.size > maxKeptBytes) return
        kept[fileName] = LoadedFont(fileName, bytes)
        keptBytes += bytes.size
    }

    /** 交过并留下的字体，换播放器时交给新的。 */
    @Synchronized
    fun snapshot(): List<LoadedFont> = kept.values.toList()

    @Synchronized
    internal fun clear() {
        kept.clear()
        keptBytes = 0
    }

    companion object {
        /** 一般的字幕组字体是子集化的，几十个也就几 MB；整套没子集化的字体常有一二十 MB。 */
        const val MAX_KEPT_BYTES = 32L * 1024 * 1024
    }
}

/** 交给过 libass 的一个字体文件。[fileName] 是片子里附件的文件名，用来和服务器列出的字体对上。 */
class LoadedFont internal constructor(val fileName: String, internal val bytes: ByteArray) {
    val size: Int get() = bytes.size

    override fun toString(): String = "LoadedFont($fileName, $size bytes)"
}
