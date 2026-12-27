package io.github.gladtbam.koi.player.engine

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import java.io.IOException
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * 从服务器读视频，跟不上播放时用几个连接同时读，见 [ParallelReader] 和 [ConnectionPlanner]。用户为这台服务器打开了才用它。
 *
 * 只有服务器自己给的、知道长度、能从中间读的文件才这样。被转到别的主机（网盘、CDN）时一直用一个连接：
 * 那边往往限制连接数，超过了可能封掉服务器主人的账号。
 */
@OptIn(UnstableApi::class)
internal class ParallelDataSource(
    private val sources: ServerHttpDataSource.Factory,
    private val parallel: ParallelLoading,
) : DataSource {
    private val listeners = mutableListOf<TransferListener>()
    private var first: ServerHttpDataSource? = null
    private var reader: DataReader? = null
    private var parallelReader: ParallelReader? = null
    private var uri: Uri? = null
    private var headers: Map<String, List<String>> = emptyMap()

    override fun open(dataSpec: DataSpec): Long {
        val source = newSource(partialOnly = false)
        first = source
        val length = source.open(dataSpec)
        uri = source.uri
        headers = source.responseHeaders
        val whole = dataSpec.length == C.LENGTH_UNSET.toLong() && length != C.LENGTH_UNSET.toLong()
        reader = if (whole && source.fromServer && source.acceptsRanges) {
            ParallelReader(
                first = SourceConnection(source),
                position = dataSpec.position,
                end = dataSpec.position + length,
                limits = parallel.limits,
                wanted = { parallel.connections },
                open = { position, size -> openAt(dataSpec, position, size) },
                onChunkFailed = parallel::onChunkFailed,
                executor = THREADS,
            ).also {
                parallelReader = it
                // 之后由它关
                first = null
            }
        } else {
            source
        }
        return length
    }

    private fun openAt(dataSpec: DataSpec, position: Long, length: Long?): VideoConnection {
        // 分块时服务器必须只给要的那一段：给了整个文件的话，每一块都要从头下载
        val source = newSource(partialOnly = length != null)
        try {
            source.open(dataSpec.subrange(position - dataSpec.position, length ?: C.LENGTH_UNSET.toLong()))
            if (length != null && !source.fromServer) throw IOException("分块被转到了别的主机")
        } catch (e: IOException) {
            source.close()
            throw e
        }
        return SourceConnection(source)
    }

    private fun newSource(partialOnly: Boolean): ServerHttpDataSource =
        sources.createDataSource(partialOnly).also { source -> listeners.forEach(source::addTransferListener) }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = checkNotNull(reader).read(buffer, offset, length)

    override fun getUri(): Uri? = uri

    override fun getResponseHeaders(): Map<String, List<String>> = headers

    override fun addTransferListener(transferListener: TransferListener) {
        listeners += transferListener
    }

    override fun close() {
        val opened = parallelReader
        val source = first
        parallelReader = null
        first = null
        reader = null
        uri = null
        headers = emptyMap()
        opened?.close()
        source?.close()
    }

    private class SourceConnection(private val source: ServerHttpDataSource) : VideoConnection, DataReader by source {
        override fun cancel() = source.cancel()

        override fun close() = source.close()
    }

    class Factory(
        private val sources: ServerHttpDataSource.Factory,
        private val parallel: ParallelLoading,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource = ParallelDataSource(sources, parallel)
    }

    private companion object {
        /** 读分块的线程，闲一会儿就没了。 */
        val THREADS: Executor = Executors.newCachedThreadPool { task ->
            Thread(task, "Koi:video").apply { isDaemon = true }
        }
    }
}

/** 一次播放的多连接加载。 */
@OptIn(UnstableApi::class)
internal class ParallelLoading(
    val limits: ParallelLimits,
    val planner: ConnectionPlanner = ConnectionPlanner(limits.connections, hasMemory = { freeJavaMemory() >= limits.maxBytes * 2L }),
) {
    /** 服务器拒绝时调用一次，在读分块的线程上。 */
    @Volatile
    var onRefused: () -> Unit = {}

    @Volatile
    private var refused = false

    /** 现在该用几个。 */
    val connections: Int get() = planner.wanted

    fun onChunkFailed(error: IOException) {
        val code = (error as? HttpDataSource.InvalidResponseCodeException)?.responseCode
        val refusal = code in REFUSED
        planner.failed(refusal)
        if (refusal && !refused) {
            refused = true
            onRefused()
        }
    }

    private companion object {
        /** 没有权限、请求太多、服务暂时不可用：第一个连接好好的，多开的却这样，就是不让多开。 */
        val REFUSED = setOf(403, 429, 503)
    }
}

/** Java 内存离上限还有多少。 */
internal fun freeJavaMemory(): Long {
    val runtime = Runtime.getRuntime()
    return runtime.maxMemory() - (runtime.totalMemory() - runtime.freeMemory())
}
