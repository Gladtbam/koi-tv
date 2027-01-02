package io.github.gladtbam.koi.feature.home

import androidx.compose.runtime.Immutable
import io.github.gladtbam.koi.core.data.CustomHomeRow
import io.github.gladtbam.koi.core.data.NewItems
import io.github.gladtbam.koi.core.data.NextUp
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.ServerError

data class HomeUiState(
    val accountName: String = "",
    val serverName: String = "",
    val content: HomeContent = HomeContent.Loading,
    val loggingOut: Boolean = false,
    /** 新入库的，只在 [HomeRow.Items.marksNew] 的行里标出来，见 [NewItems]。 */
    val newItems: Set<String> = emptySet(),
)

sealed interface HomeContent {
    data object Loading : HomeContent

    /** 服务器上没有用户能访问的媒体库。 */
    data object Empty : HomeContent

    /** 有媒体库，但没有继续观看、接下来，也没有新添加的内容。媒体库从左侧导航打开。 */
    data object NothingToShow : HomeContent

    /** 首页的每一行都在设置里设成了不显示。 */
    data object AllRowsHidden : HomeContent

    data class Error(val error: ServerError) : HomeContent

    data class Rows(val rows: List<HomeRow>) : HomeContent
}

/** 首页的一行。 */
@Immutable
sealed interface HomeRow {
    /** 在列表里的唯一标识，用来保持滚动和焦点位置。 */
    val key: String

    data class Items(
        override val key: String,
        val title: RowTitle,
        val style: CardStyle,
        val items: List<MediaItem>,
        /** 这一行没列完时，最后放一张“查看全部”，打开它。标题用这一行的，不用里面的名字。 */
        val more: CustomHomeRow? = null,
    ) : HomeRow {
        /** 这一行要不要标出新入库的：收藏、推荐和自己加的行不是为了看有什么新的，不标。 */
        val marksNew: Boolean get() = title == RowTitle.ContinueWatching || title == RowTitle.NextUp ||
            title is RowTitle.Latest
    }
}

sealed interface RowTitle {
    data object ContinueWatching : RowTitle
    data object NextUp : RowTitle
    data object Favorites : RowTitle
    data object Suggestions : RowTitle
    data class Latest(val libraryName: String) : RowTitle
    data class Custom(val name: String) : RowTitle
}

enum class CardStyle {
    /** 竖版海报，2:3。 */
    POSTER,

    /** 和海报一样列片名、年份和角标，图换成横的，16:9。 */
    LANDSCAPE,

    /** 横版缩略图，16:9，写着是哪一集。 */
    THUMB,
}
