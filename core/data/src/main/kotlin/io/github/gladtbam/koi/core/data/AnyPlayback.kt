package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.data.dlna.CastReceiver
import io.github.gladtbam.koi.core.data.remote.RemoteControl
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * 这台电视正在播放：服务器上的，或者手机投来的。这时不测速、不同步设置，也不刷新页面，免得抢网速、突然变样。
 * 要避开播放的事都看它，不单独看其中一种。
 */
internal fun anyPlayback(remoteControl: RemoteControl, castReceiver: CastReceiver): Flow<Boolean> =
    combine(remoteControl.hasPlayer, castReceiver.isPlaying) { player, cast -> player || cast }.distinctUntilChanged()
