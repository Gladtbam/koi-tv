package io.github.gladtbam.koi.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.designsystem.theme.KoiTheme
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.ui.TitleLogo
import io.github.gladtbam.koi.core.ui.TitleLogoImage
import io.github.gladtbam.koi.core.ui.episodeCode
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.workTitle

/** 暂停多久没按键后显示 [PauseInfoOverlay]。 */
internal const val PAUSE_INFO_DELAY_MS = 5_000L

/** 停在画面上，没有在加载、出错或者提示睡眠定时。 */
internal val PlayerUiState.Ready.isPaused: Boolean
    get() = !isPlaying && !isBuffering && error == null && sleepPromptSeconds == null

/**
 * 暂停一会儿后盖在画面上：压暗画面，显示片名、第几集和简介，离开一阵回来看得到在看什么。
 * 文字放在左侧中间，让开底部的字幕。
 */
@Composable
internal fun PauseInfoOverlay(state: PlayerUiState.Ready, logo: TitleLogo?, modifier: Modifier = Modifier) {
    val item = state.item
    val isEpisode = item.type == MediaType.EPISODE
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(KoiTheme.colors.pauseScrim)
            .padding(horizontal = KoiDimens.SafeAreaHorizontal, vertical = KoiDimens.SafeAreaVertical),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.Start,
    ) {
        Text(
            text = stringResource(R.string.player_paused),
            style = MaterialTheme.typography.labelLarge,
            color = KoiTheme.colors.playerTextSecondary,
        )
        if (logo != null) {
            TitleLogoImage(logo, Alignment.CenterStart, Modifier.padding(vertical = 8.dp))
        } else {
            Text(
                text = workTitle(item),
                style = MaterialTheme.typography.displaySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = TextMaxWidth).padding(top = 8.dp),
            )
        }
        val about = if (isEpisode) {
            listOfNotNull(episodeCode(item), item.name)
        } else {
            listOfNotNull(item.productionYear?.toString())
        }
        val name = listOfNotNull(workTitle(item).takeIf { logo != null })
        val subtitle = joinWithDot(name + about + listOfNotNull(filmPartText(item)))
        if (subtitle.isNotEmpty()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.titleLarge,
                maxLines = if (logo != null) 2 else 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = TextMaxWidth).padding(top = 4.dp),
            )
        }
        state.overview?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodyLarge,
                color = KoiTheme.colors.playerTextSecondary,
                maxLines = 6,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = TextMaxWidth).padding(top = 16.dp),
            )
        }
    }
}

private val TextMaxWidth = 560.dp
