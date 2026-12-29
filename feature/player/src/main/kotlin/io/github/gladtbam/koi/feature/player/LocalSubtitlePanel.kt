package io.github.gladtbam.koi.feature.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.tv.material3.LocalTextStyle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.data.lan.LanPageState
import io.github.gladtbam.koi.core.data.subtitles.LocalSubtitle
import io.github.gladtbam.koi.core.designsystem.theme.withoutShadowOnDarkContent
import io.github.gladtbam.koi.core.ui.ActionListItem
import io.github.gladtbam.koi.core.ui.LanUrls
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.core.ui.TrackListItem
import io.github.gladtbam.koi.core.ui.spokenNow
import io.github.gladtbam.koi.core.ui.subtitleFormatLabel
import io.github.gladtbam.koi.core.ui.tryRequestFocus

/**
 * 右侧的“从手机添加字幕”面板：上面是手机或电脑要打开的地址，下面是这一集已经添加的，可以删除。
 * 显示时开着收字幕的网页（[onOpen]），收起或离开 Koi 时关掉（[onClose]）。传来后播放页换上它、面板随之收起。
 */
@Composable
internal fun LocalSubtitlePanel(
    page: LanPageState,
    subtitles: List<LocalSubtitle>,
    onOpen: () -> Unit,
    onClose: () -> Unit,
    onDelete: (LocalSubtitle) -> Unit,
    modifier: Modifier = Modifier,
) {
    LifecycleStartEffect(Unit) {
        onOpen()
        onStopOrDispose { onClose() }
    }
    val addressFocus = remember { FocusRequester() }
    // 按了一次、等着再按一次确认删除的那条
    var confirming by remember { mutableStateOf<Int?>(null) }
    // 打开时、删掉有焦点的那行以后，焦点都放在地址上
    LaunchedEffect(subtitles.map { it.id }) {
        withFrameNanos { }
        addressFocus.tryRequestFocus()
    }

    PanelColumn(stringResource(R.string.player_subtitle_add_from_phone), modifier) {
        item(key = "title") { SectionTitle(stringResource(R.string.player_subtitle_add_from_phone)) }
        item(key = "address") {
            ActionListItem(
                onClick = {},
                modifier = Modifier.focusRequester(addressFocus),
                headlineContent = {
                    LanPageAddress(page, failed = stringResource(R.string.player_subtitle_page_failed))
                },
                supportingContent = {
                    Text(
                        stringResource(R.string.player_subtitle_add_hint),
                        style = LocalTextStyle.current.withoutShadowOnDarkContent(),
                    )
                },
            )
        }
        if (subtitles.isNotEmpty()) {
            item(key = "added-title") { SectionTitle(stringResource(R.string.player_subtitle_added)) }
            items(subtitles, key = { "local/${it.id}" }) { subtitle ->
                val confirm = if (confirming == subtitle.id) {
                    stringResource(R.string.player_subtitle_delete_confirm)
                } else {
                    null
                }
                TrackListItem(
                    headline = subtitle.name,
                    supporting = confirm
                        ?: stringResource(
                            R.string.player_subtitle_delete_hint,
                            subtitleFormatLabel(subtitle.format).orEmpty(),
                        ),
                    selected = false,
                    onClick = {
                        if (confirming == subtitle.id) onDelete(subtitle) else confirming = subtitle.id
                    },
                    showRadio = false,
                    modifier = Modifier
                        .onFocusChanged { if (!it.hasFocus && confirming == subtitle.id) confirming = null }
                        .spokenNow(confirm),
                )
            }
        }
    }
}

/** 局域网网页 [page] 的地址和二维码，或者为什么没有。[failed] 是打不开时说什么。放在能获得焦点的一行里。 */
@Composable
internal fun LanPageAddress(page: LanPageState, failed: String) {
    val urls = (page as? LanPageState.Ready)?.urls.orEmpty()
    // 有焦点时底色变浅，文字不要阴影
    val style = LocalTextStyle.current.withoutShadowOnDarkContent()
    val large = MaterialTheme.typography.titleLarge.copy(shadow = style.shadow)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        when {
            page == LanPageState.Starting -> Text(stringResource(R.string.player_subtitle_page_starting), style = style)
            page == LanPageState.Failed -> Text(failed, style = style)
            page == LanPageState.NotAllowed -> Text(stringResource(UiR.string.ui_lan_not_allowed), style = style)
            urls.isEmpty() -> Text(stringResource(R.string.player_subtitle_page_no_network), style = style)
            else -> {
                Text(stringResource(R.string.player_subtitle_page_open), style = style)
                LanUrls(urls, Modifier.padding(vertical = 4.dp), large)
            }
        }
    }
}
