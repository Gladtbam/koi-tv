package io.github.gladtbam.koi.core.designsystem.image

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter

/** 模糊预览只需要很小的分辨率，放大后本来就是糊的。 */
private const val PREVIEW_SIZE = 20

/** 把 BlurHash 解码成占位图；没有或格式不对时返回 null。同一个字符串只解码一次。 */
@Composable
fun rememberBlurHashPainter(hash: String?): Painter? = remember(hash) {
    val pixels = hash?.let { BlurHash.decode(it, PREVIEW_SIZE, PREVIEW_SIZE) } ?: return@remember null
    val bitmap = Bitmap.createBitmap(pixels, PREVIEW_SIZE, PREVIEW_SIZE, Bitmap.Config.ARGB_8888)
    BitmapPainter(bitmap.asImageBitmap())
}
