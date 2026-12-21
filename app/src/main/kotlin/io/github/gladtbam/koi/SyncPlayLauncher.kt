package io.github.gladtbam.koi

import android.app.Application
import android.content.Intent
import android.widget.Toast
import io.github.gladtbam.koi.core.data.syncplay.SyncPlay
import io.github.gladtbam.koi.core.data.syncplay.SyncPlayNotice
import io.github.gladtbam.koi.feature.player.PlayerActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 把一起看接到应用上：组开始播一项而没有播放页时打开播放页，有人加入、离开等弹出提示。
 * 有页面显示时才连接服务器，由 [AppForeground] 告诉 [SyncPlay]。
 */
internal class SyncPlayLauncher(
    private val application: Application,
    private val syncPlay: SyncPlay,
) {

    fun start(scope: CoroutineScope) {
        syncPlay.start()
        // 打开页面、弹提示都在主线程上做
        scope.launch(Dispatchers.Main) {
            syncPlay.playRequests.collect { request ->
                application.startActivity(
                    PlayerActivity.intent(application, request).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
        scope.launch(Dispatchers.Main) {
            syncPlay.notices.collect { notice ->
                Toast.makeText(application, notice.text(), Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun SyncPlayNotice.text(): String = when (this) {
        is SyncPlayNotice.Joined -> application.getString(R.string.syncplay_notice_joined, groupName)
        SyncPlayNotice.Left -> application.getString(R.string.syncplay_notice_left)
        is SyncPlayNotice.UserJoined -> application.getString(R.string.syncplay_notice_user_joined, userName)
        is SyncPlayNotice.UserLeft -> application.getString(R.string.syncplay_notice_user_left, userName)
        SyncPlayNotice.GroupGone -> application.getString(R.string.syncplay_notice_group_gone)
        SyncPlayNotice.LibraryAccessDenied -> application.getString(R.string.syncplay_notice_access_denied)
    }
}
