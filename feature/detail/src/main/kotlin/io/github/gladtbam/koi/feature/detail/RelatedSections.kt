package io.github.gladtbam.koi.feature.detail

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.SuggestionChip
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.model.CastMember
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.TitleFacet
import io.github.gladtbam.koi.core.ui.CardRow
import io.github.gladtbam.koi.core.ui.EpisodeCard
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.PersonCard
import io.github.gladtbam.koi.core.ui.PosterCard
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.core.ui.castSubtitle
import io.github.gladtbam.koi.core.ui.restorableFocus

/** 页面最下面依次是预告片和花絮、所属合集（每个合集一行）、演职人员、类型和标签、更多类似；没有的不显示。 */
internal fun LazyListScope.relatedSections(
    detail: ItemDetail,
    related: RelatedItems,
    focusMemory: FocusMemory,
    onOpenItem: (String) -> Unit,
    onOpenPerson: (String) -> Unit,
    onOpenFacet: (TitleFacet) -> Unit,
    onPlayExtra: (MediaItem) -> Unit,
) {
    if (related.extras.isNotEmpty()) {
        item(key = "extras") {
            CardRow(title = stringResource(R.string.detail_extras), modifier = Modifier.showWholeOnFocus()) {
                items(related.extras, key = { it.id }) { extra ->
                    EpisodeCard(
                        item = extra,
                        onClick = { onPlayExtra(extra) },
                        modifier = Modifier.restorableFocus(focusMemory, "extra/${extra.id}"),
                    )
                }
            }
        }
    }
    related.collections.forEach { row ->
        item(key = "collection/${row.collection.id}") {
            ItemsRow(
                title = stringResource(R.string.detail_collection_row, row.collection.name),
                items = row.items,
                focusKeyPrefix = "collection/${row.collection.id}",
                focusMemory = focusMemory,
                onOpenItem = onOpenItem,
            )
        }
    }
    castSection(detail.people, focusMemory, onOpenPerson)
    // 单集的类型和标签一般是照抄剧集的，在剧集页上点
    if (detail.item.type != MediaType.EPISODE) facetSection(detail.facets, focusMemory, onOpenFacet)
    if (related.similar.isNotEmpty()) {
        item(key = "similar") {
            ItemsRow(
                title = stringResource(R.string.detail_similar),
                items = related.similar,
                focusKeyPrefix = "similar",
                focusMemory = focusMemory,
                onOpenItem = onOpenItem,
            )
        }
    }
}

/** 类型、制作公司和标签一行，点了列出服务器上的同类；没有时不显示。 */
@OptIn(ExperimentalTvMaterial3Api::class)
private fun LazyListScope.facetSection(
    facets: List<TitleFacet>,
    focusMemory: FocusMemory,
    onOpenFacet: (TitleFacet) -> Unit,
) {
    if (facets.isEmpty()) return
    item(key = "facets") {
        CardRow(title = stringResource(R.string.detail_facets), modifier = Modifier.showWholeOnFocus()) {
            items(facets, key = { "${it.kind}/${it.id}" }) { facet ->
                SuggestionChip(
                    onClick = { onOpenFacet(facet) },
                    modifier = Modifier.restorableFocus(focusMemory, "facet/${facet.kind}/${facet.id}"),
                ) { Text(facet.name) }
            }
        }
    }
}

@Composable
private fun ItemsRow(
    title: String,
    items: List<MediaItem>,
    focusKeyPrefix: String,
    focusMemory: FocusMemory,
    onOpenItem: (String) -> Unit,
) {
    CardRow(title = title, modifier = Modifier.showWholeOnFocus()) {
        items(items, key = { it.id }) { item ->
            PosterCard(
                item = item,
                onClick = { onOpenItem(item.id) },
                modifier = Modifier.restorableFocus(focusMemory, "$focusKeyPrefix/${item.id}"),
            )
        }
    }
}

/** 演职人员一行；没有时不显示。 */
private fun LazyListScope.castSection(
    people: List<CastMember>,
    focusMemory: FocusMemory,
    onOpenPerson: (String) -> Unit,
) {
    if (people.isEmpty()) return
    item(key = "cast") {
        CardRow(title = stringResource(UiR.string.ui_cast), modifier = Modifier.showWholeOnFocus()) {
            items(people, key = { it.personId }) { member ->
                PersonCard(
                    name = member.name,
                    subtitle = castSubtitle(member),
                    image = member.image,
                    onClick = { onOpenPerson(member.personId) },
                    modifier = Modifier.restorableFocus(focusMemory, "person/${member.personId}"),
                )
            }
        }
    }
}
