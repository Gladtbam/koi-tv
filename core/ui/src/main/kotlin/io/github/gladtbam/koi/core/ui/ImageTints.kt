package io.github.gladtbam.koi.core.ui

import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.compose.LocalPlatformContext
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import io.github.gladtbam.koi.core.designsystem.theme.ImageTint
import io.github.gladtbam.koi.core.model.ItemImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 从 [image] 里取的颜色，页面用它配强调色。设置里关掉了、还没读到、图里没有鲜明的颜色时为 null。 */
@Composable
fun rememberImageTint(image: ItemImage?): ImageTint? {
    if (image == null || !LocalInterfaceEffects.current.posterColors) return null
    val context = LocalPlatformContext.current
    val tint by produceState(ImageTints.known(image), image) { value = ImageTints.of(context, image) }
    return tint
}

/** 取过的记着，返回这一页时马上就有。 */
private object ImageTints {
    /** 里面可能是 null：看过了，没有鲜明的颜色。 */
    private class Found(val tint: ImageTint?)

    private val found = LruCache<String, Found>(64)

    fun known(image: ItemImage): ImageTint? = found[image.url]?.tint

    suspend fun of(context: PlatformContext, image: ItemImage): ImageTint? {
        found[image.url]?.let { return it.tint }
        // 看颜色用一张很小的就够了，不和显示用的图抢内存
        val request = ImageRequest.Builder(context)
            .data(image)
            .size(WIDTH_PX, HEIGHT_PX)
            .allowHardware(false)
            .memoryCachePolicy(CachePolicy.DISABLED)
            .build()
        val result = SingletonImageLoader.get(context).execute(request) as? SuccessResult ?: return null
        return withContext(Dispatchers.Default) {
            val bitmap = result.image.toBitmap()
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            ImageTint.of(pixels).also { found.put(image.url, Found(it)) }
        }
    }

    private const val WIDTH_PX = 64
    private const val HEIGHT_PX = 96
}
