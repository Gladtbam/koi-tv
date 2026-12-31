package io.github.gladtbam.koi.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.TitleDisplay
import kotlinx.coroutines.flow.StateFlow

/** 片名显示译名还是原名。[seriesTitles] 是剧集 ID 到原名，还没有的用 [need] 去问；为 null 时不问，单集就只有译名。 */
@Immutable
internal class ShownTitles(
    val display: TitleDisplay = TitleDisplay.TRANSLATED,
    val seriesTitles: Map<String, String> = emptyMap(),
    val need: ((String) -> Unit)? = null,
)

private val LocalShownTitles = compositionLocalOf { ShownTitles() }

/** [content] 里的片名按 [display] 显示，单集所属剧集的原名来自 [seriesTitles]，见 [ShownTitles]。 */
@Composable
fun ProvideShownTitles(
    display: StateFlow<TitleDisplay>,
    seriesTitles: StateFlow<Map<String, String>>,
    need: (String) -> Unit,
    content: @Composable () -> Unit,
) {
    val shown by display.collectAsState()
    val titles by seriesTitles.collectAsState()
    val value = remember(shown, titles, need) { ShownTitles(shown, titles, need) }
    CompositionLocalProvider(LocalShownTitles provides value, content = content)
}

/** [content] 里是别的服务器上的内容：不能拿它们的 ID 去问当前的服务器，单集的剧名只显示译名。按播放键也不能直接播。 */
@Composable
fun OtherServerItems(content: @Composable () -> Unit) {
    val current = LocalShownTitles.current
    CompositionLocalProvider(
        LocalShownTitles provides ShownTitles(current.display),
        LocalPlayItem provides null,
        content = content,
    )
}

/** 作品的名字：单集和季是所属的剧名，其他是自己的名字。 */
@Composable
fun workTitle(item: MediaItem): String = when {
    item.type == MediaType.EPISODE || item.type == MediaType.SEASON -> seriesTitle(item) ?: item.name
    LocalShownTitles.current.display == TitleDisplay.ORIGINAL -> item.originalTitle ?: item.name
    else -> item.name
}

/** 单集和季所属的剧名；没有时为 null。 */
@Composable
fun seriesTitle(item: MediaItem): String? {
    val titles = LocalShownTitles.current
    val id = item.seriesId
    val need = titles.need
    if (item.seriesName == null || id == null || need == null ||
        titles.display != TitleDisplay.ORIGINAL
    ) {
        return item.seriesName
    }
    LaunchedEffect(id, need) { need(id) }
    return titles.seriesTitles[id] ?: item.seriesName
}

/** 片名显示译名、旁边再写上的原名；不用写时为 null。 */
@Composable
internal fun addedOriginalTitle(item: MediaItem): String? =
    item.originalTitle.takeIf { LocalShownTitles.current.display == TitleDisplay.BOTH }

/** 详情页上片名之外的另一个名字：片名是原名时是译名，否则是原名 [originalTitle]。 */
@Composable
fun otherTitle(item: MediaItem, originalTitle: String?): String? =
    if (LocalShownTitles.current.display == TitleDisplay.ORIGINAL && item.originalTitle != null) {
        item.name
    } else {
        originalTitle
    }
