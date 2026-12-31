package io.github.gladtbam.koi.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gladtbam.koi.core.designsystem.theme.KoiDimens
import io.github.gladtbam.koi.core.icons.KoiIcon
import io.github.gladtbam.koi.core.icons.KoiIcons
import io.github.gladtbam.koi.core.model.PlayingElsewhere
import io.github.gladtbam.koi.core.ui.ActionListItem
import io.github.gladtbam.koi.core.ui.FocusMemory
import io.github.gladtbam.koi.core.ui.HeaderClock
import io.github.gladtbam.koi.core.ui.episodeCode
import io.github.gladtbam.koi.core.ui.joinWithDot
import io.github.gladtbam.koi.core.ui.positionText
import io.github.gladtbam.koi.core.ui.restorableFocus
import io.github.gladtbam.koi.core.ui.seriesTitle
import io.github.gladtbam.koi.core.ui.spokenAs
import io.github.gladtbam.koi.core.ui.spokenList
import io.github.gladtbam.koi.core.ui.spokenTime
import io.github.gladtbam.koi.core.ui.workTitle

@Composable
internal fun HomeHeader(
    accountName: String,
    serverName: String,
    /** 右上角的东西多、标题放不下时不显示。 */
    showsClock: Boolean = true,
    trailing: @Composable () -> Unit = {},
) {
    // 换账号、退出登录在设置页
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = KoiDimens.SafeAreaHorizontal)
            .padding(top = KoiDimens.SafeAreaVertical),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.home_title),
                style = MaterialTheme.typography.headlineMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(R.string.home_user_at_server, accountName, serverName),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        trailing()
        if (showsClock) HeaderClock()
    }
}

/** 右上角：正在别的设备上看的。 */
@Composable
internal fun ElsewhereCards(
    elsewhere: List<ElsewhereItem>,
    focusMemory: FocusMemory,
    focus: HomeFocus,
    onTakeOver: (PlayingElsewhere) -> Unit,
) {
    for (one in elsewhere) {
        key(one.playing.sessionId) {
            ElsewhereCard(
                shown = one,
                onClick = { onTakeOver(one.playing) },
                modifier = Modifier
                    .width(if (elsewhere.size > 1) ElsewhereCardNarrow else ElsewhereCardWide)
                    .restorableFocus(memory = focusMemory, key = "$HEADER_KEY/${one.playing.sessionId}")
                    .onFocusChanged {
                        if (it.isFocused) {
                            focus.backdrop = one.item.backdrop
                            // 那台设备停了、卡片没了时，焦点放到第一行
                            focus.card = FocusedCard(HEADER_KEY, 0, one.playing.sessionId, 0)
                        }
                    },
            )
        }
    }
}

/** 正在别的设备上看的一部，按一下在这台电视上接着看。 */
@Composable
private fun ElsewhereCard(shown: ElsewhereItem, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val item = shown.item
    val title = joinWithDot(listOfNotNull(seriesTitle(item) ?: workTitle(item), episodeCode(item)))
    val position = shown.playing.positionMillis
    val here = stringResource(R.string.home_elsewhere_continue)
    val spoken =
        spokenList(title, stringResource(R.string.home_elsewhere, shown.playing.deviceName, spokenTime(position)), here)
    ActionListItem(
        onClick = onClick,
        headlineContent = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Text(
                // 放不下时截掉的是最后的“在电视上接着看”
                text = joinWithDot(listOf(shown.playing.deviceName, positionText(position), here)),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        leadingContent = { KoiIcon(KoiIcons.PlayArrow, contentDescription = null, filled = true) },
        modifier = modifier
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp))
            .spokenAs(spoken),
    )
}

private val ElsewhereCardWide = 360.dp

/** 两张并排时。 */
private val ElsewhereCardNarrow = 290.dp
