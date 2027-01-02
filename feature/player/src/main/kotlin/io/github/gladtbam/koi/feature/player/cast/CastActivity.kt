package io.github.gladtbam.koi.feature.player.cast

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.viewModels
import dagger.hilt.android.AndroidEntryPoint
import io.github.gladtbam.koi.feature.player.SoundLoss
import io.github.gladtbam.koi.feature.player.VideoActivity

/** 播放手机投来的视频（DLNA）。播什么不在 Intent 里，见 [CastViewModel]。 */
@AndroidEntryPoint
class CastActivity : VideoActivity() {

    private val viewModel: CastViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showVideoPage { CastPlayerScreen(viewModel = viewModel, onExit = ::exit) }
    }

    /** 刚结束播放、这一页还没关掉时手机又投来一个：这一页已经用完了，换一个新的。 */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!viewModel.uiState.value.finished) return
        finish()
        startActivity(intent(this))
    }

    override fun onSoundLost(loss: SoundLoss) = viewModel.onSoundLost(loss)

    /** 手机上马上变成停止。 */
    override fun exit() {
        viewModel.leave()
        finish()
    }

    companion object {
        fun intent(context: Context): Intent = Intent(context, CastActivity::class.java)
    }
}
