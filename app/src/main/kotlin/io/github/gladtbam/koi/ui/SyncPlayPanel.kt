package io.github.gladtbam.koi.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gladtbam.koi.R
import io.github.gladtbam.koi.core.data.syncplay.SyncPlayState
import io.github.gladtbam.koi.core.model.SyncPlayAccess
import io.github.gladtbam.koi.core.model.SyncPlayGroup
import io.github.gladtbam.koi.core.model.SyncPlayGroupState
import io.github.gladtbam.koi.core.ui.ChoicePanel
import io.github.gladtbam.koi.core.ui.joinWithDot

/** 面板里的一行：新建组、加入某个组，或者离开现在的组。 */
private sealed interface SyncPlayOption {
    data object Create : SyncPlayOption

    data class Join(val group: SyncPlayGroup) : SyncPlayOption

    data object Leave : SyncPlayOption
}

/**
 * 一起看的面板，从右侧弹出。不在组里时列出服务器上的组和“新建组”；在组里时显示组里有谁，可以离开。
 * 加入或新建后服务器确认了，面板自己换成组里的样子。
 */
@Composable
fun SyncPlayPanel(viewModel: SyncPlayViewModel, onDismiss: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val groups by viewModel.groups.collectAsStateWithLifecycle()
    val access by viewModel.access.collectAsStateWithLifecycle()
    val userName by viewModel.userName.collectAsStateWithLifecycle()
    val requestFailed by viewModel.requestFailed.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.onOpened() }

    val inGroup = state as? SyncPlayState.InGroup
    // 打开时、离开后都读一次，可以加入别的组。播放时组没有了，回到还开着的面板上，打开时读到的也已经旧了
    // 电视刚从后台回来时还连不上，等问到这个账号能不能用一起看了再读
    val ready = access != SyncPlayAccess.NONE
    LaunchedEffect(inGroup == null, ready) { if (inGroup == null && ready) viewModel.loadGroups() }
    val options: List<SyncPlayOption> = when {
        inGroup != null -> listOf(SyncPlayOption.Leave)
        !ready -> emptyList()
        else -> buildList {
            if (access == SyncPlayAccess.CREATE_AND_JOIN) add(SyncPlayOption.Create)
            (groups as? GroupList.Loaded)?.groups?.forEach { add(SyncPlayOption.Join(it)) }
        }
    }
    val description = when {
        requestFailed -> stringResource(R.string.syncplay_request_failed)
        inGroup != null -> stringResource(
            R.string.syncplay_in_group,
            inGroup.group.name,
            pluralStringResource(
                R.plurals.syncplay_member_count,
                inGroup.group.participants.size,
                inGroup.group.participants.size,
            ),
            inGroup.group.participants.joinToString(stringResource(R.string.syncplay_name_separator)),
        )
        !ready || groups is GroupList.Loading -> stringResource(R.string.syncplay_loading)
        groups is GroupList.Failed -> stringResource(R.string.syncplay_load_failed)
        (groups as? GroupList.Loaded)?.groups?.isEmpty() == true -> stringResource(R.string.syncplay_no_groups)
        else -> stringResource(R.string.syncplay_intro)
    }
    val defaultName = stringResource(R.string.syncplay_group_name, userName.orEmpty())
    ChoicePanel(
        title = stringResource(R.string.nav_syncplay),
        options = options,
        isSelected = { false },
        label = { option ->
            when (option) {
                SyncPlayOption.Create -> stringResource(R.string.syncplay_create)
                is SyncPlayOption.Join -> option.group.name
                SyncPlayOption.Leave -> stringResource(R.string.syncplay_leave)
            }
        },
        optionDetail = { option ->
            (option as? SyncPlayOption.Join)?.group?.let { group ->
                joinWithDot(
                    listOf(
                        pluralStringResource(
                            R.plurals.syncplay_member_count,
                            group.participants.size,
                            group.participants.size,
                        ),
                        stringResource(group.state.label()),
                    ),
                )
            }
        },
        onSelect = { option ->
            when (option) {
                SyncPlayOption.Create -> viewModel.create(defaultName)
                is SyncPlayOption.Join -> viewModel.join(option.group.id)
                SyncPlayOption.Leave -> viewModel.leave()
            }
        },
        onDismiss = onDismiss,
        description = description,
        // 加入、新建后留在面板上，看到组里的人；离开后也留着，可以加入别的组
        closeOnSelect = false,
        showSelection = false,
    )
}

private fun SyncPlayGroupState.label(): Int = when (this) {
    SyncPlayGroupState.IDLE -> R.string.syncplay_state_idle
    SyncPlayGroupState.WAITING -> R.string.syncplay_state_waiting
    SyncPlayGroupState.PAUSED -> R.string.syncplay_state_paused
    SyncPlayGroupState.PLAYING -> R.string.syncplay_state_playing
}
