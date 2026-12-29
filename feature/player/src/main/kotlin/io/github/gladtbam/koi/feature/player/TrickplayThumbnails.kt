package io.github.gladtbam.koi.feature.player

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.os.Build
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.github.gladtbam.koi.core.model.TrickplayInfo
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** 一张缩略图在拼图里的位置。 */
internal data class TrickplayCell(val tile: Int, val x: Int, val y: Int)

/** 缩略图拼图的计算，见 [TrickplayInfo]。 */
internal object TrickplayGrid {

    /** 拖动预览大约这么宽（像素）。服务器有多种宽度时，选不超过它的最大一种，都超过时选最小的。 */
    private const val PREFERRED_MAX_WIDTH = 480

    fun choose(options: List<TrickplayInfo>): TrickplayInfo? =
        options.filter { it.width <= PREFERRED_MAX_WIDTH }.maxByOrNull { it.width } ?: options.minByOrNull { it.width }

    /** [positionMillis] 用第几张缩略图。 */
    fun thumbnailIndex(info: TrickplayInfo, positionMillis: Long): Int =
        (positionMillis.coerceAtLeast(0) / info.intervalMillis).toInt().coerceIn(0, info.thumbnailCount - 1)

    fun cell(info: TrickplayInfo, thumbnailIndex: Int): TrickplayCell {
        val inTile = thumbnailIndex % info.thumbnailsPerTile
        return TrickplayCell(
            tile = thumbnailIndex / info.thumbnailsPerTile,
            x = (inTile % info.tileWidth) * info.width,
            y = (inTile / info.tileWidth) * info.height,
        )
    }
}

/**
 * 按播放位置取服务器生成的缩略图。一张拼图有上百张缩略图，整张解码要二十多 MB 内存，
 * 弱盒子吃不消，所以只缓存 JPEG 原文件，用的时候只解出需要的那一小块。
 *
 * 拼图在 [scope] 里下载：一直按着方向键拖动时，等缩略图的协程不断被取消，下载不跟着取消，
 * 下载完后面的位置都能用上。
 */
internal class TrickplayThumbnails(
    val info: TrickplayInfo,
    private val scope: CoroutineScope,
    private val fetchTile: suspend (index: Int) -> ByteArray?,
) {
    private val mutex = Mutex()
    private val tiles = object : LinkedHashMap<Int, ByteArray>(MAX_CACHED_TILES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, ByteArray>?): Boolean =
            size > MAX_CACHED_TILES
    }

    /** 取不到的拼图不再重试，免得拖动时一直请求。 */
    private val failedTiles = mutableSetOf<Int>()
    private val downloads = mutableMapOf<Int, Deferred<ByteArray?>>()
    private var decoderTile = -1
    private var decoder: BitmapRegionDecoder? = null

    /** [thumbnailIndex] 对应的缩略图；取不到时为 null。 */
    suspend fun thumbnail(thumbnailIndex: Int): ImageBitmap? = mutex.withLock {
        val cell = TrickplayGrid.cell(info, thumbnailIndex)
        val bytes = tileBytes(cell.tile) ?: return@withLock null
        withContext(Dispatchers.Default) { decode(cell, bytes) }?.asImageBitmap()
    }

    /** 调用时要拿着 [mutex]。 */
    private suspend fun tileBytes(tile: Int): ByteArray? {
        tiles[tile]?.let { return it }
        if (tile in failedTiles) return null
        val download = downloads.getOrPut(tile) { scope.async { fetchTile(tile) } }
        val bytes = download.await()
        downloads.remove(tile)
        if (bytes == null) failedTiles += tile else tiles[tile] = bytes
        return bytes
    }

    private fun decode(cell: TrickplayCell, bytes: ByteArray): Bitmap? = try {
        val decoder = if (decoderTile == cell.tile) decoder else null
        val current = decoder ?: newDecoder(bytes).also {
            this.decoder?.recycle()
            this.decoder = it
            decoderTile = cell.tile
        }
        // 拼图最后一行可能不满，越界的部分裁掉
        val region = Rect(cell.x, cell.y, cell.x + info.width, cell.y + info.height)
        if (!region.intersect(0, 0, current.width, current.height)) {
            null
        } else {
            current.decodeRegion(region, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 })
        }
    } catch (e: IOException) {
        Log.w(TAG, "缩略图拼图 ${cell.tile} 解码失败", e)
        null
    } catch (e: IllegalArgumentException) {
        Log.w(TAG, "缩略图拼图 ${cell.tile} 解码失败", e)
        null
    }

    private fun newDecoder(bytes: ByteArray): BitmapRegionDecoder =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            BitmapRegionDecoder.newInstance(bytes, 0, bytes.size)
        } else {
            @Suppress("DEPRECATION")
            BitmapRegionDecoder.newInstance(bytes, 0, bytes.size, false)
        } ?: throw IOException("不是能解码的图片")

    private companion object {
        const val TAG = "KoiTrickplay"
        const val MAX_CACHED_TILES = 4
    }
}
