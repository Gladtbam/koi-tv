package io.github.gladtbam.koi.feature.search

import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.Person
import io.github.gladtbam.koi.core.model.SearchCategory
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.TitleFacet

data class SearchUiState(
    /** [content] 对应的搜索词，已去掉首尾空白。 */
    val query: String = "",
    val content: SearchContent = SearchContent.Idle,
    /** 其他服务器上的结果，一台一组，没有结果的不列。比当前账号的晚出来，搜一台显示一台。 */
    val others: List<OtherServerResults> = emptyList(),
)

internal val SearchUiState.hasResults: Boolean get() = content is SearchContent.Results || others.isNotEmpty()

sealed interface SearchContent {
    /** 还没输入。 */
    data object Idle : SearchContent

    data object Loading : SearchContent

    data object NoResults : SearchContent

    data class Error(val error: ServerError) : SearchContent

    /**
     * 有结果的分类，按 [SearchCategory] 的顺序，没有结果的分类不列。
     * 后面是名字匹配的类型、制作公司和标签 [facets]，最后一行是演职人员 [people]。
     */
    data class Results(
        val rows: List<SearchRow>,
        val people: List<Person> = emptyList(),
        val facets: List<TitleFacet> = emptyList(),
    ) : SearchContent
}

data class SearchRow(val category: SearchCategory, val items: List<MediaItem>)

/** 在 [serverName] 上登录的账号 [account]（会话的 key）搜到的。 */
data class OtherServerResults(val account: String, val serverName: String, val rows: List<SearchRow>)
