package io.github.gladtbam.koi.feature.screensaver

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import io.github.gladtbam.koi.core.data.ScreensaverSettings
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.designsystem.theme.OnVideoTextShadow
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.ui.TitleLogoImage
import io.github.gladtbam.koi.core.ui.clockFormat
import io.github.gladtbam.koi.core.ui.rememberTitleLogo
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

/** 背景图最宽要这么大：1080p 电视上原样显示，更大的屏幕放大一点也看不出来，解码后的内存不至于太大。 */
private const val MAX_IMAGE_WIDTH_PX = 1920

/** 换图时淡入淡出的时长；[animate] 为 false 时直接切换。 */
private const val CROSSFADE_MILLIS = 1_500

private const val MINUTE_MILLIS = 60_000L

/**
 * 屏保画面：铺满屏幕的背景图，每隔一阵换一张，角落里是片名和时钟。
 * 文字每换一张图换到另一侧，时钟也跟着换，免得长时间显示在同一处烧屏。
 * 还没有图可放时只显示时钟，同样隔一阵换个角落。
 *
 * [animate] 为 false（低档设备）时换图不做淡入淡出。
 */
@Composable
fun Screensaver(slides: ScreensaverSlides, animate: Boolean, modifier: Modifier = Modifier) {
    val context = LocalPlatformContext.current
    val container = LocalWindowInfo.current.containerSize
    val width = container.width.takeIf { it > 0 }?.coerceAtMost(MAX_IMAGE_WIDTH_PX) ?: MAX_IMAGE_WIDTH_PX
    val height = width * 9 / 16
    val flow = remember(slides, context, width) {
        val loader = SingletonImageLoader.get(context)
        slides.slides { image -> loader.execute(backdropRequest(context, image, width, height)) is SuccessResult }
    }
    val slide by flow.collectAsStateWithLifecycle(initialValue = null)
    val settings by slides.settings.collectAsStateWithLifecycle(initialValue = null)

    Box(modifier = modifier.fillMaxSize().background(KoiTheme.colors.videoBackground)) {
        Crossfade(
            targetState = slide,
            animationSpec = if (animate) tween(CROSSFADE_MILLIS) else snap(),
            label = "screensaver",
        ) { shown ->
            val current = settings
            when {
                // 设置还没读出来时先不画，免得关掉的片名闪一下
                shown == null || current == null -> Unit
                shown.item == null -> ClockOnly(index = shown.index)
                else -> Slide(
                    item = shown.item,
                    index = shown.index,
                    request = backdropRequest(context, shown.item.backdrop, width, height),
                    settings = current,
                )
            }
        }
    }
}

/** 和预先下载时用一样的请求，显示时直接从内存缓存里取。 */
private fun backdropRequest(context: PlatformContext, image: Any?, width: Int, height: Int): ImageRequest =
    ImageRequest.Builder(context).data(image).size(width, height).build()

@Composable
private fun Slide(item: MediaItem, index: Int, request: ImageRequest, settings: ScreensaverSettings) {
    val scrim = KoiTheme.colors.playerScrim
    // 偶数页片名在左下、时钟在右上，奇数页反过来
    val onLeft = index % 2 == 0
    Box(
        modifier = Modifier
            .fillMaxSize()
            .drawWithCache {
                // 有字的下边和上边压暗，很亮的图上叠的字也看得清；中间保持原样
                val clear = scrim.copy(alpha = 0f)
                val bottom = Brush.verticalGradient(0.5f to clear, 1f to scrim)
                val top = Brush.verticalGradient(0f to scrim, 0.3f to clear)
                onDrawWithContent {
                    drawContent()
                    if (settings.showTitle) drawRect(bottom)
                    if (settings.showClock) drawRect(top)
                }
            },
    ) {
        AsyncImage(
            model = request,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
    val padding = Modifier.padding(horizontal = KoiDimens.SafeAreaHorizontal, vertical = KoiDimens.SafeAreaVertical)
    Box(modifier = Modifier.fillMaxSize().then(padding)) {
        if (settings.showClock) {
            Clock(
                alignment = if (onLeft) Alignment.End else Alignment.Start,
                modifier = Modifier.align(if (onLeft) Alignment.TopEnd else Alignment.TopStart),
            )
        }
        if (settings.showTitle) {
            ItemInfo(
                item = item,
                alignment = if (onLeft) Alignment.Start else Alignment.End,
                modifier = Modifier
                    .align(if (onLeft) Alignment.BottomStart else Alignment.BottomEnd)
                    .fillMaxWidth(INFO_WIDTH_FRACTION),
            )
        }
    }
}

@Composable
private fun ItemInfo(item: MediaItem, alignment: Alignment.Horizontal, modifier: Modifier = Modifier) {
    val textAlign = if (alignment == Alignment.End) TextAlign.End else TextAlign.Start
    Column(modifier = modifier, horizontalAlignment = alignment, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val logo = rememberTitleLogo(item.logo)
        if (logo != null) {
            TitleLogoImage(logo, if (alignment == Alignment.End) Alignment.BottomEnd else Alignment.BottomStart)
        } else {
            Text(
                text = item.name,
                style = MaterialTheme.typography.headlineLarge.onImage(),
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = textAlign,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        itemDetail(item, withName = logo != null)?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.titleMedium.onImage(),
                color = KoiTheme.colors.playerTextSecondary,
                textAlign = textAlign,
            )
        }
    }
}

/** “2019 · 电影”：年份和类型，都没有时为 null。[withName] 时片名写在最前面。 */
@Composable
private fun itemDetail(item: MediaItem, withName: Boolean): String? {
    val type = when (item.type) {
        MediaType.MOVIE -> stringResource(R.string.screensaver_movie)
        MediaType.SERIES -> stringResource(R.string.screensaver_series)
        else -> null
    }
    return listOfNotNull(
        item.name.takeIf { withName },
        item.productionYear?.toString(),
        type,
    ).joinToString(" · ").ifEmpty { null }
}

/** 还没有图可放：黑底上只有时钟，四个角轮流放。 */
@Composable
private fun ClockOnly(index: Int) {
    val corner = CLOCK_CORNERS[index % CLOCK_CORNERS.size]
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = KoiDimens.SafeAreaHorizontal, vertical = KoiDimens.SafeAreaVertical),
    ) {
        val end = corner == Alignment.TopEnd || corner == Alignment.BottomEnd
        Clock(alignment = if (end) Alignment.End else Alignment.Start, modifier = Modifier.align(corner))
    }
}

/** 时间和日期，按系统的 12/24 小时制显示，每分钟更新。 */
@Composable
private fun Clock(alignment: Alignment.Horizontal, modifier: Modifier = Modifier) {
    val context = LocalPlatformContext.current
    val locale = LocalConfiguration.current.locales[0]
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(MINUTE_MILLIS - now % MINUTE_MILLIS)
            now = System.currentTimeMillis()
        }
    }
    val time = remember(now, context) { timeText(context, now) }
    val date = remember(now, locale) { dateText(locale, now) }
    Column(modifier = modifier, horizontalAlignment = alignment) {
        Text(
            text = time,
            style = MaterialTheme.typography.displaySmall.onImage(),
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = date,
            style = MaterialTheme.typography.titleMedium.onImage(),
            color = KoiTheme.colors.playerTextSecondary,
        )
    }
}

private fun timeText(context: Context, now: Long): String = clockFormat(context).format(Date(now))

/**
 * “12月20日星期日”。月份和星期几的名字按界面的语言写：系统屏保不改进程的默认语言，
 * 设置里固定了界面语言时，按默认语言写会和系统语言混在一起（“12月20日Sunday”）。
 */
private fun dateText(locale: Locale, now: Long): String =
    SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "MMMMdEEEE"), locale).format(Date(now))

/** 图上的字都垫一层暗影，图很亮时也看得清。 */
private fun TextStyle.onImage(): TextStyle = copy(shadow = OnVideoTextShadow)

/** 片名最多占屏幕宽度的这么多，长片名换行，不和另一侧的时钟挤在一起。 */
private const val INFO_WIDTH_FRACTION = 0.6f

private val CLOCK_CORNERS = listOf(Alignment.TopStart, Alignment.TopEnd, Alignment.BottomEnd, Alignment.BottomStart)
