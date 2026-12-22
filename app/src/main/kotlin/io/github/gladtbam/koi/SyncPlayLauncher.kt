package io.github.gladtbam.koi

import android.app.Application
import android.content.Intent
import android.widget.Toast
import io.github.gladtbam.koi.core.data.AppLanguageSetting
import io.github.gladtbam.koi.core.data.ReadySession
import io.github.gladtbam.koi.core.data.syncplay.SyncPlay
import io.github.gladtbam.koi.core.data.syncplay.SyncPlayNotice
import io.github.gladtbam.koi.feature.player.PlayerActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 把一起看接到应用上：组开始播一项而没有播放页时打开播放页，有人加入、离开等弹出提示。
 * 有页面显示、选好了账号时才连接服务器，见 [ReadySession]。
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

    /** 按设置里选的界面语言取文字：应用本身的资源跟着系统语言走。 */
    private fun SyncPlayNotice.text(): String {
        val context = AppLanguageSetting.localized(application)
        return when (this) {
            is SyncPlayNotice.Joined -> context.getString(R.string.syncplay_notice_joined, groupName)
            SyncPlayNotice.Left -> context.getString(R.string.syncplay_notice_left)
            is SyncPlayNotice.UserJoined -> context.getString(R.string.syncplay_notice_user_joined, userName)
            is SyncPlayNotice.UserLeft -> context.getString(R.string.syncplay_notice_user_left, userName)
            SyncPlayNotice.GroupGone -> context.getString(R.string.syncplay_notice_group_gone)
            SyncPlayNotice.LibraryAccessDenied -> context.getString(R.string.syncplay_notice_access_denied)
        }
    }
}
