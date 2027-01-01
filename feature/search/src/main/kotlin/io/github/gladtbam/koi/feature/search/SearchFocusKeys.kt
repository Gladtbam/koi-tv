package io.github.gladtbam.koi.feature.search

import androidx.compose.foundation.lazy.items
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.Person
import io.github.gladtbam.koi.core.model.TitleFacet

/** 搜索页各个控件记焦点用的键。 */
internal const val FIELD_KEY = "field"
internal const val VOICE_KEY = "voice"
internal const val RETRY_KEY = "retry"
internal const val STATUS_KEY = "status"
internal const val HISTORY_KEY = "history"
internal const val PEOPLE_KEY = "people"
internal const val FACETS_KEY = "facets"

/** 右边能获得焦点的控件，用来判断焦点所在的那一项还在不在。 */
internal fun SearchUiState.focusKeys(history: List<String>): Set<String> = buildSet {
    fun addRows(prefix: String, rows: List<SearchRow>) =
        rows.forEach { row -> row.items.forEach { add(resultKey(prefix, row, it)) } }
    when (val content = content) {
        is SearchContent.Results -> {
            addRows("", content.rows)
            content.facets.forEach { add(facetKey(it)) }
            content.people.forEach { add(personKey(it)) }
        }
        is SearchContent.Error -> add(RETRY_KEY)
        SearchContent.Idle -> if (history.isNotEmpty()) {
            history.forEach { add("$HISTORY_KEY/$it") }
            add("$HISTORY_KEY-clear")
        }
        SearchContent.Loading, SearchContent.NoResults -> Unit
    }
    if (content != SearchContent.Loading) others.forEach { addRows("${it.account}/", it.rows) }
}

internal fun resultKey(prefix: String, row: SearchRow, item: MediaItem) = "$prefix${row.category}/${item.id}"

internal fun personKey(person: Person) = "$PEOPLE_KEY/${person.id}"

internal fun facetKey(facet: TitleFacet) = "$FACETS_KEY/${facet.kind}/${facet.id}"
