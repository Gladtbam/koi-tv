package io.github.gladtbam.koi.feature.search

import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.SuggestionChip
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.model.Person
import io.github.gladtbam.koi.core.model.TitleFacet
import io.github.gladtbam.koi.core.ui.CardRow
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.PersonCard
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.restorableFocus

/** 名字匹配的演职人员，卡片和详情页的“演职人员”一样。 */
@Composable
internal fun PeopleRow(people: List<Person>, focusMemory: FocusMemory, onOpenPerson: (personId: String) -> Unit) {
    CardRow(title = stringResource(R.string.search_row_people), startPadding = ResultsStartPadding) {
        items(people, key = { it.id }) { person ->
            PersonCard(
                name = person.name,
                subtitle = null,
                image = person.image,
                onClick = { onOpenPerson(person.id) },
                modifier = Modifier.restorableFocus(focusMemory, key = personKey(person)),
            )
        }
    }
}

/** 名字匹配的类型、制作公司和标签，按下列出里面的全部作品。光看名字不一定分得清，所以写明是哪一种。 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun FacetsRow(facets: List<TitleFacet>, focusMemory: FocusMemory, onOpenFacet: (TitleFacet) -> Unit) {
    CardRow(title = stringResource(R.string.search_row_facets), startPadding = ResultsStartPadding) {
        items(facets, key = { facetKey(it) }) { facet ->
            SuggestionChip(
                onClick = { onOpenFacet(facet) },
                modifier = Modifier.restorableFocus(focusMemory, key = facetKey(facet)),
            ) {
                Text(joinWithDot(listOf(facet.name, facet.kind.title())))
            }
        }
    }
}

@Composable
private fun TitleFacet.Kind.title(): String = stringResource(
    when (this) {
        TitleFacet.Kind.GENRE -> R.string.search_facet_genre
        TitleFacet.Kind.STUDIO -> R.string.search_facet_studio
        TitleFacet.Kind.TAG -> R.string.search_facet_tag
    },
)
