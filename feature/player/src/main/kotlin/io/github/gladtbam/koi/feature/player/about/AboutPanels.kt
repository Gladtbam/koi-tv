package io.github.gladtbam.koi.feature.player.about

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.LocalTextStyle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.designsystem.theme.withoutShadowOnDarkContent
import io.github.gladtbam.koi.core.model.CastMember
import io.github.gladtbam.koi.core.model.ItemImage
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.ui.ActionListItem
import io.github.gladtbam.koi.core.ui.NetworkImage
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.core.ui.StopSpeakingWhenGone
import io.github.gladtbam.koi.core.ui.castSubtitle
import io.github.gladtbam.koi.core.ui.episodeCode
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.spokenWhenChanged
import io.github.gladtbam.koi.core.ui.stopSpeaking
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import io.github.gladtbam.koi.core.ui.workTitle
import io.github.gladtbam.koi.feature.player.FocusOnOpen
import io.github.gladtbam.koi.feature.player.PanelColumn
import io.github.gladtbam.koi.feature.player.R
import io.github.gladtbam.koi.feature.player.SectionTitle

/**
 * “简介和演职人员”，从“更多”面板进入。[returning] 表示刚从某个人的作品返回，焦点回到那个人上。
 */
@Composable
internal fun AboutPanel(
    item: MediaItem,
    overview: String?,
    returning: Boolean,
    onOpenPerson: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: AboutViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel, item.id) { viewModel.show(item) }
    val people = (state.people as? Loadable.Loaded)?.value.orEmpty()
    val opened = if (returning) people.indexOfFirst { it.personId == state.person?.personId } else -1
    val focus = remember { FocusRequester() }
    FocusOnOpen(focus)
    // 换行的简介一段一项，长的才能用上下键翻
    val paragraphs = remember(overview) { overview.orEmpty().lines().map(String::trim).filter(String::isNotEmpty) }
    val title = stringResource(R.string.player_about)
    PanelColumn(
        title = title,
        modifier = modifier,
        state = rememberLazyListState(
            initialFirstVisibleItemIndex = if (opened < 0) 0 else opened + maxOf(paragraphs.size, 1),
        ),
    ) {
        item(key = "title") {
            val name = item.name.takeIf { item.type == MediaType.EPISODE }
            SectionTitle(joinWithDot(listOfNotNull(workTitle(item), episodeCode(item), name)))
        }
        items(maxOf(paragraphs.size, 1), key = { "overview/$it" }) { index ->
            ActionListItem(
                onClick = {},
                modifier = if (index == 0 && opened < 0) Modifier.focusRequester(focus) else Modifier,
                headlineContent = {
                    PanelText(
                        paragraphs.getOrNull(index) ?: stringResource(R.string.player_about_no_overview),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                },
            )
        }
        item(key = "cast") { SectionTitle(stringResource(UiR.string.ui_cast)) }
        statusItem(state.people, empty = R.string.player_about_no_people, onRetry = {
            focus.tryRequestFocus()
            viewModel.show(item)
        })
        items(people.size, key = { "person/${people[it].personId}" }) { index ->
            val member = people[index]
            PersonItem(
                member = member,
                onClick = {
                    viewModel.openPerson(member)
                    onOpenPerson()
                },
                modifier = if (index == opened) Modifier.focusRequester(focus) else Modifier,
            )
        }
    }
}

/** 一个人在媒体库里的其他作品，按下展开简介。返回键回到演职人员。 */
@Composable
internal fun PersonWorksPanel(modifier: Modifier = Modifier, viewModel: AboutViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val person = state.person ?: return
    val works = (state.works as? Loadable.Loaded)?.value.orEmpty()
    val focus = remember { FocusRequester() }
    FocusOnOpen(focus)
    val title = stringResource(R.string.player_about_works, person.name)
    StopSpeakingWhenGone()
    PanelColumn(title, modifier) {
        item(key = "person") {
            PersonItem(person, onClick = {}, modifier = Modifier.focusRequester(focus))
        }
        item(key = "title") { SectionTitle(title) }
        statusItem(state.works, empty = R.string.player_about_works_empty, onRetry = {
            focus.tryRequestFocus()
            viewModel.openPerson(person)
        })
        items(works, key = { "work/${it.id}" }) { work ->
            WorkItem(
                work,
                state.openWork?.takeIf { it.id == work.id }?.overview,
                onClick = { viewModel.toggleWork(work) },
            )
        }
    }
}

/** 正在读、没读到、读到了但是空的。没读到时按下重试，那一项随即消失，[onRetry] 要先把焦点交给别的。 */
private fun LazyListScope.statusItem(content: Loadable<List<*>>, empty: Int, onRetry: () -> Unit) {
    if (content == Loadable.Failed) {
        item(key = "failed") {
            ActionListItem(
                onClick = onRetry,
                headlineContent = { PanelText(stringResource(R.string.player_about_failed), maxLines = 2) },
            )
        }
        return
    }
    val text = if (content is Loadable.Loaded) {
        empty.takeIf { content.value.isEmpty() }
    } else {
        R.string.player_about_loading
    }
    if (text != null) {
        item(key = "status") {
            Text(
                text = stringResource(text),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = KoiTheme.colors.playerTextSecondary,
            )
        }
    }
}

@Composable
private fun PersonItem(member: CastMember, onClick: () -> Unit, modifier: Modifier = Modifier) {
    ActionListItem(
        onClick = onClick,
        modifier = modifier,
        leadingContent = { SmallPoster(member.image) },
        headlineContent = { PanelText(member.name, maxLines = 1) },
        supportingContent = castSubtitle(member)?.let { { PanelText(it, maxLines = 2) } },
    )
}

@Composable
private fun WorkItem(work: MediaItem, overview: Loadable<String>?, onClick: () -> Unit) {
    val about = if (work.type == MediaType.EPISODE) {
        listOfNotNull(episodeCode(work), work.name)
    } else {
        listOfNotNull(work.productionYear?.toString())
    }
    val expanded = when (overview) {
        null -> null
        Loadable.Loading -> stringResource(R.string.player_about_loading)
        Loadable.Failed -> stringResource(R.string.player_about_failed)
        is Loadable.Loaded -> overview.value.ifEmpty { stringResource(R.string.player_about_no_overview) }
    }
    val supporting = listOfNotNull(joinWithDot(about).ifEmpty { null }, expanded).joinToString("\n")
    val context = LocalContext.current
    ActionListItem(
        onClick = {
            // 收起时不再接着念
            if (expanded != null) stopSpeaking(context)
            onClick()
        },
        modifier = Modifier.spokenWhenChanged(expanded),
        leadingContent = { SmallPoster(work.poster) },
        headlineContent = { PanelText(workTitle(work), maxLines = 2) },
        supportingContent = supporting.ifEmpty { null }?.let { { PanelText(it) } },
    )
}

/** 没有图片时空着，各行的文字仍然对齐。 */
@Composable
private fun SmallPoster(image: ItemImage?) {
    val size = Modifier.size(width = 40.dp, height = 60.dp).clip(RoundedCornerShape(4.dp))
    if (image == null) Spacer(size) else NetworkImage(image, size)
}

/** 有焦点时底色变浅，文字不要阴影。 */
@Composable
private fun PanelText(text: String, maxLines: Int = Int.MAX_VALUE, style: TextStyle = LocalTextStyle.current) =
    Text(text = text, style = style.withoutShadowOnDarkContent(), maxLines = maxLines, overflow = TextOverflow.Ellipsis)
