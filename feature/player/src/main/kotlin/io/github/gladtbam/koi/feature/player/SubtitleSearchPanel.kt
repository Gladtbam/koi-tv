package io.github.gladtbam.koi.feature.player

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.LocalTextStyle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.designsystem.theme.withoutShadowOnDarkContent
import io.github.gladtbam.koi.core.model.RemoteSubtitle
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.ui.ActionListItem
import io.github.gladtbam.koi.core.ui.LOADING_SPEECH_DELAY_MS
import io.github.gladtbam.koi.core.ui.R as UiR
import io.github.gladtbam.koi.core.ui.TrackListItem
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.loadErrorMessage
import io.github.gladtbam.koi.core.ui.spokenList
import io.github.gladtbam.koi.core.ui.spokenNow
import io.github.gladtbam.koi.core.ui.spokenWhenChanged
import io.github.gladtbam.koi.core.ui.tryRequestFocus
import java.text.NumberFormat
import java.util.Locale

/**
 * 右侧的在线字幕面板：最上面是搜索语言，下面是搜索、下载的进度和搜到的字幕。
 * 选一条就让服务器下载，下载好后播放页换上它、面板随之收起。返回键回到字幕面板。
 */
@Composable
internal fun SubtitleSearchPanel(
    search: RemoteSubtitleSearch?,
    onPickLanguage: () -> Unit,
    onRetry: () -> Unit,
    onDownload: (RemoteSubtitle) -> Unit,
    modifier: Modifier = Modifier,
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        firstFocus.tryRequestFocus()
    }
    val locale = LocalConfiguration.current.locales[0]
    val phase = search?.phase ?: RemoteSubtitlePhase.Searching
    // 有的服务器同一条会给两遍，列表里重复会崩溃
    val results = remember(search?.results) { search?.results.orEmpty().distinctBy { it.id } }
    val found = if (phase == RemoteSubtitlePhase.Done && results.isNotEmpty()) {
        pluralStringResource(
            R.plurals.player_subtitle_found,
            results.size,
            results.size,
        )
    } else {
        null
    }

    PanelColumn(stringResource(R.string.player_subtitle_search_title), modifier) {
        item(key = "title") { SectionTitle(stringResource(R.string.player_subtitle_search_title)) }
        item(key = "language") {
            TrackListItem(
                headline = stringResource(R.string.player_subtitle_search_language),
                supporting = search?.let { SubtitleSearchLanguages.name(it.language, locale) },
                selected = false,
                onClick = onPickLanguage,
                showRadio = false,
                // 焦点在这一行上等着，搜到了由它念
                modifier = Modifier.focusRequester(firstFocus).spokenWhenChanged(found),
            )
        }
        // 列出结果时没有这一行：按下结果后才多出来，焦点所在的一行留在原处
        if (phase != RemoteSubtitlePhase.Done || results.isEmpty()) {
            item(key = "status") {
                StatusRow(
                    phase = phase,
                    onRetry = {
                        // 重新搜时这一行就没了，先把焦点移走
                        firstFocus.tryRequestFocus()
                        onRetry()
                    },
                )
            }
        }
        // 下载中照样能按（不变灰，免得焦点所在的一行失去焦点），播放页这时不接着下载别的
        if (phase !is RemoteSubtitlePhase.Searching && phase !is RemoteSubtitlePhase.SearchFailed) {
            // 几个字幕网站有时给出同一条，重复的会让列表崩溃
            items(results, key = { "remote/${it.id}" }) { subtitle ->
                ResultItem(subtitle, locale = locale, onClick = { onDownload(subtitle) })
            }
        }
    }
}

/** 搜索语言的列表，选了就按它重新搜。返回键回到在线字幕面板。 */
@Composable
internal fun SubtitleLanguagePanel(selected: String?, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    val selectedFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        selectedFocus.tryRequestFocus()
    }
    val locale = LocalConfiguration.current.locales[0]
    PanelColumn(stringResource(R.string.player_subtitle_search_language), modifier) {
        item(key = "title") { SectionTitle(stringResource(R.string.player_subtitle_search_language)) }
        items(SubtitleSearchLanguages.codes, key = { "language/$it" }) { code ->
            TrackListItem(
                headline = SubtitleSearchLanguages.name(code, locale),
                supporting = null,
                selected = code == selected,
                onClick = { onSelect(code) },
                modifier = if (code == selected) Modifier.focusRequester(selectedFocus) else Modifier,
            )
        }
    }
}

/** 搜索、下载到哪一步了；搜索失败时按下重试，其余的只是说明。[RemoteSubtitlePhase.Done] 时是没有搜到。 */
@Composable
private fun StatusRow(phase: RemoteSubtitlePhase, onRetry: () -> Unit) {
    val (headline, supporting) = when (phase) {
        RemoteSubtitlePhase.Searching -> stringResource(R.string.player_subtitle_searching) to null
        RemoteSubtitlePhase.Done ->
            stringResource(R.string.player_subtitle_search_empty) to stringResource(
                R.string.player_subtitle_search_empty_detail,
            )
        is RemoteSubtitlePhase.SearchFailed ->
            stringResource(R.string.player_subtitle_search_failed) to stringResource(
                phase.error.remoteSubtitleMessage(),
            )
        is RemoteSubtitlePhase.Downloading -> stringResource(R.string.player_subtitle_downloading) to
            phase.subtitle.name
        is RemoteSubtitlePhase.Waiting -> stringResource(R.string.player_subtitle_waiting) to phase.subtitle.name
        is RemoteSubtitlePhase.DownloadFailed ->
            stringResource(R.string.player_subtitle_download_failed) to stringResource(
                phase.error.remoteSubtitleMessage(),
            )
        RemoteSubtitlePhase.NotAppeared ->
            stringResource(R.string.player_subtitle_not_appeared) to stringResource(
                R.string.player_subtitle_not_appeared_detail,
            )
        is RemoteSubtitlePhase.SwitchFailed ->
            stringResource(R.string.player_subtitle_switch_failed) to stringResource(
                phase.error.remoteSubtitleMessage(),
            )
    }
    val spoken =
        Modifier.spokenNow(
            spokenList(headline, supporting),
            if (phase == RemoteSubtitlePhase.Searching) LOADING_SPEECH_DELAY_MS else 300,
        )
    if (phase is RemoteSubtitlePhase.SearchFailed) {
        // 搜索失败时这一行可以按，重新搜
        ActionListItem(
            onClick = onRetry,
            modifier = spoken,
            headlineContent = { PanelText(headline, maxLines = 2) },
            supportingContent = supporting?.let { { PanelText(it, maxLines = 3) } },
        )
    } else {
        // 其余的只是说明，焦点不停在这里；不用变灰的列表项，免得字太淡
        Column(
            modifier = spoken.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(text = headline, style = MaterialTheme.typography.titleMedium)
            supporting?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = KoiTheme.colors.playerTextSecondary,
                )
            }
        }
    }
}

/** 搜到的一条字幕：名称，下面是来源、格式、下载次数、评分和标记。 */
@Composable
private fun ResultItem(subtitle: RemoteSubtitle, locale: Locale, onClick: () -> Unit) {
    val details = buildList {
        subtitle.provider?.takeIf { it.isNotBlank() }?.let(::add)
        subtitle.format?.takeIf { it.isNotBlank() }?.let { add(it.uppercase(Locale.ROOT)) }
        subtitle.downloadCount?.takeIf { it > 0 }?.let { count ->
            add(
                pluralStringResource(
                    R.plurals.player_subtitle_downloads,
                    count,
                    NumberFormat.getIntegerInstance(locale).format(count),
                ),
            )
        }
        subtitle.rating?.takeIf { it > 0f }?.let {
            add(stringResource(R.string.player_subtitle_rating, String.format(locale, "%.1f", it)))
        }
        if (subtitle.hashMatch) add(stringResource(R.string.player_subtitle_hash_match))
        if (subtitle.isForced) add(stringResource(UiR.string.ui_track_forced))
        if (subtitle.isHearingImpaired) add(stringResource(UiR.string.ui_track_hearing_impaired))
        if (subtitle.machineTranslated) add(stringResource(R.string.player_subtitle_machine_translated))
    }
    ActionListItem(
        onClick = onClick,
        headlineContent = { PanelText(subtitle.name, maxLines = 2) },
        supportingContent = details.takeIf { it.isNotEmpty() }?.let { { PanelText(joinWithDot(it), maxLines = 2) } },
    )
}

@Composable
private fun PanelText(text: String, maxLines: Int) {
    Text(
        text = text,
        style = LocalTextStyle.current.withoutShadowOnDarkContent(),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

@StringRes
private fun ServerError.remoteSubtitleMessage(): Int = when (this) {
    ServerError.NOT_ALLOWED -> R.string.player_subtitle_error_not_allowed
    ServerError.UNREACHABLE,
    ServerError.SECURE_CONNECTION_FAILED,
    ServerError.ITEM_NOT_FOUND,
    ServerError.TRANSCODE_NOT_ALLOWED,
    ServerError.TRANSCODE_UNAVAILABLE,
    -> loadErrorMessage()
    // 字幕插件出错（比如字幕网站的账号不对）时服务器一般返回 500
    else -> R.string.player_subtitle_error_server
}
