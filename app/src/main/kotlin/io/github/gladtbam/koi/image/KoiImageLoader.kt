package io.github.gladtbam.koi.image

import android.content.Context
import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.map.Mapper
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.Options
import coil3.request.allowRgb565
import coil3.request.crossfade
import coil3.size.pxOrElse
import io.github.gladtbam.koi.core.model.ItemImage
import io.github.gladtbam.koi.core.model.ServerRoutes
import io.github.gladtbam.koi.core.model.ServerTls
import io.github.gladtbam.koi.player.engine.DeviceTier
import io.github.gladtbam.koi.server.common.forServer
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath

/** 电视存储空间小，图片缓存设个上限。 */
private const val DISK_CACHE_BYTES = 100L * 1024 * 1024

/** 拿不到显示尺寸时向服务器要的宽度。 */
private const val FALLBACK_WIDTH_PX = 480

/** 全应用共用的图片加载器，缓存大小和画质按设备档位调整。 */
internal object KoiImageLoader {

    fun create(context: Context, tier: DeviceTier, tls: ServerTls, routes: ServerRoutes): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                add(ItemImageMapper())
                add(
                    OkHttpNetworkFetcherFactory(
                        callFactory = { OkHttpClient.Builder().forServer(tls, routes).build() },
                    ),
                )
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, tier.memoryCachePercent)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve("image_cache").toOkioPath())
                    .maxSizeBytes(DISK_CACHE_BYTES)
                    .build()
            }
            // 低档设备不做淡入动画，用 RGB565 解码，图片占用的内存减半
            .crossfade(tier != DeviceTier.LOW)
            .allowRgb565(tier == DeviceTier.LOW)
            .build()

    /** 占应用可用内存的比例。 */
    private val DeviceTier.memoryCachePercent: Double
        get() = when (this) {
            DeviceTier.HIGH -> 0.25
            DeviceTier.MID -> 0.2
            DeviceTier.LOW -> 0.15
        }
}

/**
 * 按图片实际显示的宽度向服务器要图，服务器缩小后再传，省流量也省解码内存。
 *
 * 宽度往上凑成 [WIDTH_STEP_PX] 的倍数：同一张海报在首页、媒体库和合集里只差几个像素，网格里连左右几列都会差一个像素，
 * 照原样要的话每种宽度都要服务器缩一遍、下载一遍、各存一份。
 */
internal class ItemImageMapper : Mapper<ItemImage, String> {
    override fun map(data: ItemImage, options: Options): String =
        sizedImageUrl(data.url, steppedWidth(options.size.width.pxOrElse { FALLBACK_WIDTH_PX }))
}

private const val WIDTH_STEP_PX = 32

internal fun steppedWidth(widthPx: Int): Int = (widthPx + WIDTH_STEP_PX - 1) / WIDTH_STEP_PX * WIDTH_STEP_PX

internal fun sizedImageUrl(url: String, maxWidthPx: Int): String {
    val separator = if ('?' in url) '&' else '?'
    return "$url${separator}maxWidth=$maxWidthPx"
}
