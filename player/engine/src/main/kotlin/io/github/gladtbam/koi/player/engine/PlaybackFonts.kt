package io.github.gladtbam.koi.player.engine

/**
 * 这次播放交给 libass 的字体：片子里的附件，或者服务器转码时单独下载的。
 *
 * 换播放方式时（切换画质、换成服务器转码）会新建播放器和 libass，字体要重新交一遍。libass 只在建渲染器时读字体，
 * 字幕要等字体都交进去才能开始读；重新下载时字体多就要等一两分钟，网速慢时更久。所以把交过的字体留着，
 * 换播放器时直接交给新的，只下载缺的。
 *
 * 留着的字体占 Java 内存，最多留多少见 [maxKeptBytes]，再多的不留，换播放器时重新下载。
 * 同一个字体只交一次、只留一份：每次回到文件开头，MKV 的附件都会再读一遍，而 libass 收下的要到播放结束才释放。
 */
class PlaybackFonts internal constructor(
    /** 交给 libass。 */
    private val addToLibass: (fileName: String, bytes: ByteArray) -> Unit,
    private val maxKeptBytes: Long,
) {
    private val handed = HashSet<Triple<String, Int, Int>>()
    private val kept = LinkedHashMap<String, LoadedFont>()
    private var keptBytes = 0L

    /** 交给 libass，没超过上限时留下。可能在不同的线程上同时调用。 */
    @Synchronized
    internal fun add(fileName: String, bytes: ByteArray) {
        if (!handed.add(Triple(fileName, bytes.size, bytes.contentHashCode()))) return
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
        handed.clear()
        kept.clear()
        keptBytes = 0
    }

    companion object {
        private const val MIB = 1024L * 1024

        /**
         * 系统给每个应用的 Java 内存上限是 [memoryClass]（MB）时最多留多少。一般的字幕组字体是子集化的，几十个也就几 MB，
         * 总是留得下；整套没子集化的常有一二十 MB，上限只有 48 MB 的盒子上和播放缓冲放在一起就满了，画面刚出来就报错。
         */
        internal fun maxKeptBytes(memoryClass: Int): Long = ((memoryClass - 48) / 3).coerceIn(4, 32) * MIB
    }
}

/** 交给过 libass 的一个字体文件。[fileName] 是片子里附件的文件名，用来和服务器列出的字体对上。 */
class LoadedFont internal constructor(val fileName: String, internal val bytes: ByteArray) {
    val size: Int get() = bytes.size

    override fun toString(): String = "LoadedFont($fileName, $size bytes)"
}
