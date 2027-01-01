package io.github.gladtbam.koi.core.data.syncplay

import io.github.gladtbam.koi.core.model.SyncPlayCommand
import io.github.gladtbam.koi.core.model.SyncPlayGroup
import io.github.gladtbam.koi.core.model.SyncPlayQueue
import io.github.gladtbam.koi.core.model.SyncPlayQueueItem

/** 这台设备在不在一起看的组里。 */
sealed interface SyncPlayState {
    data object Off : SyncPlayState

    /** 在组 [group] 里。[queue] 是组的播放列表，还没开始播时为 null。 */
    data class InGroup(val group: SyncPlayGroup, val queue: SyncPlayQueue? = null) : SyncPlayState
}

/** 要提示给用户的事。 */
sealed interface SyncPlayNotice {
    data class Joined(val groupName: String) : SyncPlayNotice

    data object Left : SyncPlayNotice

    data class UserJoined(val userName: String) : SyncPlayNotice

    data class UserLeft(val userName: String) : SyncPlayNotice

    data object GroupGone : SyncPlayNotice

    data object LibraryAccessDenied : SyncPlayNotice
}

/** 交给播放页的事：换成播放列表里的一项，或者在某个时间播放、暂停、跳转、停止。 */
sealed interface GroupPlayerEvent {
    /** [toNext] 是往后换了一项，不是往回换、另外选了一集。 */
    data class Load(val item: SyncPlayQueueItem, val startPositionMillis: Long, val toNext: Boolean = false) :
        GroupPlayerEvent

    data class Command(val command: SyncPlayCommand) : GroupPlayerEvent

    /** 断线后又连上了，还在组里。断线期间组发来的指令都没收到。 */
    data object Reconnected : GroupPlayerEvent
}
