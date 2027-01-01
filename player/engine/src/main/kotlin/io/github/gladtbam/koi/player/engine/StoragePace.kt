package io.github.gladtbam.koi.player.engine

/** 最近下载的一段里，时间花在网络上还是写入上。便宜的 U 盘刚开始很快，写多了就慢下来，要一直看着。 */
internal class StoragePace {
    private var bytes = 0L
    private var network = 0L
    private var storage = 0L

    /** 收到 [count] 字节用了 [network] 纳秒，写进去用了 [storage] 纳秒。 */
    fun add(count: Int, network: Long, storage: Long) {
        // 隔一段减半：只看最近的
        if (bytes >= WINDOW_BYTES) {
            bytes /= 2
            this.network /= 2
            this.storage /= 2
        }
        bytes += count
        this.network += network
        this.storage += storage
    }

    /** 一大半时间在等写入，而且写得不到 [SLOW_BYTES_PER_SECOND]：本来就很快的，占一大半时间也不碍事。 */
    val storageIsSlow: Boolean
        get() = bytes >= WINDOW_BYTES / 2 && storage > network &&
            bytes * NANOS_PER_SECOND / storage < SLOW_BYTES_PER_SECOND

    private companion object {
        const val WINDOW_BYTES = 8L * 1024 * 1024
        const val NANOS_PER_SECOND = 1_000_000_000L
        const val SLOW_BYTES_PER_SECOND = 20L * 1024 * 1024
    }
}
