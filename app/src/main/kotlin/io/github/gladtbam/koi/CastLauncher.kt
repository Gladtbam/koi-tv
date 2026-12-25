package io.github.gladtbam.koi

import android.app.Application
import android.content.Intent
import io.github.gladtbam.koi.core.data.dlna.CastReceiver
import io.github.gladtbam.koi.feature.player.cast.CastActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** 把接收 DLNA 投屏接到应用上：手机投来视频时打开投屏的播放页。 */
internal class CastLauncher(
    private val application: Application,
    private val castReceiver: CastReceiver,
) {

    fun start(scope: CoroutineScope) {
        castReceiver.start(scope)
        // 打开页面在主线程上做
        scope.launch(Dispatchers.Main) {
            castReceiver.openRequests.collect {
                application.startActivity(CastActivity.intent(application).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }
}
