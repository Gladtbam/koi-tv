package io.github.gladtbam.koi.core.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.tv.material3.LocalTextStyle
import androidx.tv.material3.Text

/**
 * 局域网页面的地址，每个地址左边是手机可以扫的二维码。电视同时连着有线和 Wi-Fi 时有几个地址，
 * 手机不一定都打得开，所以每个地址各有一个码。[compact] 为 true 时只有一个地址也用小的码。
 */
@Composable
fun LanUrls(
    urls: List<String>,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    compact: Boolean = false,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        urls.forEach { url ->
            ScannableUrl(url, compact = compact || urls.size > 1) { Text(text = url, style = style) }
        }
    }
}

/** [url] 的二维码，右边是 [text]，里面要写出地址：扫不了时可以自己输入，读屏也念它。 */
@Composable
fun ScannableUrl(url: String, modifier: Modifier = Modifier, compact: Boolean = false, text: @Composable () -> Unit) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        QrCodeImage(url, size = if (compact) SmallQrSize else QrSize)
        text()
    }
}

/** 二维码。旁边要有同样内容的文字：读屏念那个，不念它。文字太长编不了时不显示。 */
@Composable
private fun QrCodeImage(text: String, size: Dp) {
    val bitmap = remember(text) { QrCode.encode(text)?.toBitmap() } ?: return
    Canvas(Modifier.size(size)) {
        drawRect(Color.White)
        // 整张放大，小格之间不会有细缝；每格取整数个像素，边缘才清楚
        val side = (this.size.minDimension / bitmap.width).toInt().coerceAtLeast(1) * bitmap.width
        val start = ((this.size.minDimension - side) / 2).toInt()
        drawImage(
            image = bitmap,
            dstOffset = IntOffset(start, start),
            dstSize = IntSize(side, side),
            filterQuality = FilterQuality.None,
        )
    }
}

/** 每格一个像素，含四周的留白。不随主题变：很多手机只认白底黑码。 */
private fun QrCode.toBitmap(): ImageBitmap {
    val side = size + QrCode.QUIET_ZONE * 2
    val pixels = IntArray(side * side) { i ->
        val x = i % side - QrCode.QUIET_ZONE
        val y = i / side - QrCode.QUIET_ZONE
        val dark = x in 0 until size && y in 0 until size && isDark(x, y)
        (if (dark) Color.Black else Color.White).toArgb()
    }
    return Bitmap.createBitmap(pixels, side, side, Bitmap.Config.ARGB_8888).asImageBitmap()
}

/** 一格 4dp（版本 2 连留白 33 格），1080p 的电视上是 8 像素，隔几米也扫得到。 */
private val QrSize = 132.dp
private val SmallQrSize = 99.dp
