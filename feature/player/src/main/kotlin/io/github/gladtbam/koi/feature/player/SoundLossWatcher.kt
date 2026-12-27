package io.github.gladtbam.koi.feature.player

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import androidx.core.content.ContextCompat
import io.github.gladtbam.koi.core.model.SoundOutput
import io.github.gladtbam.koi.core.model.SoundOutputKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** 没人在听、在看了，该停下来。 */
enum class SoundLoss {
    /** 耳机、音箱断开了，再播就从电视喇叭里放出来。 */
    HEADPHONES,

    /** HDMI 断开了：电视关了，或者线拔了。 */
    SCREEN,
}

/**
 * 盯着系统的两种广播：声音要从耳机换到喇叭（`ACTION_AUDIO_BECOMING_NOISY`），以及 HDMI 断开（`ACTION_HDMI_AUDIO_PLUG`）。
 * 只在播放页显示时开着。
 *
 * 只关电视、不关盒子时，有的电视待机后 HDMI 仍然连着，盒子不知道，这里也就收不到。
 */
internal class SoundLossWatcher(
    private val context: Context,
    scope: CoroutineScope,
    soundOutput: StateFlow<SoundOutput>,
    onLost: (SoundLoss) -> Unit,
) {
    private val rules = SoundLossRules(scope, { soundOutput.value.kind }, onLost)
    private var registered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                AudioManager.ACTION_AUDIO_BECOMING_NOISY -> rules.onBecomingNoisy()
                // 登记时马上会收到一次现在的状态
                AudioManager.ACTION_HDMI_AUDIO_PLUG ->
                    rules.onHdmi(plugged = intent.getIntExtra(AudioManager.EXTRA_AUDIO_PLUG_STATE, 0) == 1)
            }
        }
    }

    fun start() {
        if (registered) return
        registered = true
        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY).apply { addAction(AudioManager.ACTION_HDMI_AUDIO_PLUG) }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    fun stop() {
        if (!registered) return
        registered = false
        context.unregisterReceiver(receiver)
        rules.reset()
    }
}

/**
 * 耳机断开时马上停。HDMI 断开时先等 [HDMI_GRACE_MS]：换刷新率、功放切换输入时 HDMI 也会断一下再连上，那不是关电视。
 */
internal class SoundLossRules(
    private val scope: CoroutineScope,
    private val outputKind: () -> SoundOutputKind,
    private val onLost: (SoundLoss) -> Unit,
) {
    /** 还没收到过时为 null；电视机自己播放时一直是 false。 */
    private var hdmiPlugged: Boolean? = null
    private var waiting: Job? = null

    fun onBecomingNoisy() {
        when (outputKind()) {
            // 声音本来就从 HDMI 出，断开的就是它
            SoundOutputKind.HDMI, SoundOutputKind.ARC -> waitForHdmi()
            else -> onLost(SoundLoss.HEADPHONES)
        }
    }

    fun onHdmi(plugged: Boolean) {
        val before = hdmiPlugged
        hdmiPlugged = plugged
        if (plugged) reset() else if (before == true) waitForHdmi()
    }

    fun reset() {
        waiting?.cancel()
        waiting = null
    }

    private fun waitForHdmi() {
        if (waiting?.isActive == true) return
        waiting = scope.launch {
            delay(HDMI_GRACE_MS)
            onLost(SoundLoss.SCREEN)
        }
    }

    companion object {
        const val HDMI_GRACE_MS = 8_000L
    }
}
