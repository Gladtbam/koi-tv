package io.github.gladtbam.koi.feature.player

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import io.github.gladtbam.koi.core.model.SoundOutput
import io.github.gladtbam.koi.core.model.SoundOutputKind
import io.github.gladtbam.koi.player.engine.SoundOutputChoice
import io.github.gladtbam.koi.player.engine.soundOutput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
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
 * 接着 HDMI 时，系统不发前一种（它认为声音不会从喇叭里放出来），所以还要看断开的是不是正在出声的那个设备。
 * 只在播放页显示时开着。
 *
 * 只关电视、不关盒子时，有的电视待机后 HDMI 仍然连着，盒子不知道，这里也就收不到。
 * 电视机自己播放、声音经 ARC 送到回音壁时，断开的是回音壁，不是电视：接着从电视喇叭里放，不停。
 */
internal class SoundLossWatcher(
    private val context: Context,
    private val scope: CoroutineScope,
    private val outputs: SoundOutputChoice,
    onLost: (SoundLoss) -> Unit,
) {
    private val rules =
        SoundLossRules(
            scope,
            onLost,
            hasPersonal = { connected().any { soundOutput(it).isPersonal } },
            chosen = { outputs.chosen.value },
        )
    private val audioManager get() = context.getSystemService(AudioManager::class.java)
    private var registered = false
    private var watching: Job? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                AudioManager.ACTION_AUDIO_BECOMING_NOISY -> rules.onBecomingNoisy()
                AudioManager.ACTION_HDMI_AUDIO_PLUG -> onHdmi(intent)
            }
        }
    }

    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) {
            // 同一个耳机可能有几种连接方式，断开一种时另一种还在出声
            val left = connected().map(::soundOutput)
            removed.map(::soundOutput).filterNot { it in left }.forEach(rules::onRemoved)
        }
    }

    private fun connected(): Array<AudioDeviceInfo> = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)

    private fun onHdmi(intent: Intent) {
        val plugged = intent.getIntExtra(AudioManager.EXTRA_AUDIO_PLUG_STATE, 0) == 1
        rules.onHdmi(plugged = plugged && !hasArc())
    }

    private fun hasArc(): Boolean = connected().any { soundOutput(it).kind == SoundOutputKind.ARC }

    fun start() {
        if (registered) return
        registered = true
        val filter =
            IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY).apply {
                addAction(AudioManager.ACTION_HDMI_AUDIO_PLUG)
            }
        // 返回的是 HDMI 现在的状态。Android 13 起 receiver 也会收到一次，更早的只有这里有
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            ?.takeIf { it.action == AudioManager.ACTION_HDMI_AUDIO_PLUG }
            ?.let(::onHdmi)
        watching = scope.launch { outputs.current.collect(rules::onOutput) }
        audioManager.registerAudioDeviceCallback(devices, null)
    }

    fun stop() {
        if (!registered) return
        registered = false
        context.unregisterReceiver(receiver)
        audioManager.unregisterAudioDeviceCallback(devices)
        watching?.cancel()
        rules.forget()
    }
}

/** 耳机、音箱这类断开后不该接着从电视里放出来的。 */
private val SoundOutput.isPersonal: Boolean
    get() = when (kind) {
        SoundOutputKind.BLUETOOTH, SoundOutputKind.USB, SoundOutputKind.WIRED -> true
        else -> false
    }

/**
 * 系统说声音要换到喇叭时马上停。只知道耳机断开了时先等 [SWITCH_GRACE_MS]：从一个蓝牙耳机换到另一个时，系统先断开前一个
 * 再接上后一个；还接着别的耳机、音箱（[hasPersonal]）就不停，和系统的规则一样。
 * 声音正从用户选的喇叭、HDMI（[chosen]）出来时，系统说的是没在用的耳机，不停。
 * HDMI 断开时先等 [HDMI_GRACE_MS]：换刷新率、功放切换输入时 HDMI 也会断一下再连上，那不是关电视。
 */
internal class SoundLossRules(
    private val scope: CoroutineScope,
    private val onLost: (SoundLoss) -> Unit,
    private val hasPersonal: () -> Boolean,
    private val chosen: () -> SoundOutput?,
    private val now: () -> Long = SystemClock::elapsedRealtime,
) {
    /** 声音正从哪里出来，在这之前从哪里，什么时候换的。 */
    private var output = SoundOutput.UNKNOWN
    private var outputBefore = SoundOutput.UNKNOWN
    private var outputChangedAt = 0L

    /** HDMI 接着电视。还不知道时为 null；电视机自己播放时一直是 false。 */
    private var hdmiPlugged: Boolean? = null
    private var waiting: Job? = null
    private var leaving: Job? = null

    fun onBecomingNoisy() {
        // 选的是 HDMI、断开的也是它时，另有通知，见 [onHdmi]
        if (output == chosen() && !output.isPersonal) return
        val fromHdmi = when (output.kind) {
            // 声音本来就从 HDMI 出，断开的就是它
            SoundOutputKind.HDMI -> true
            // 还没出过声，不知道从哪里出：接着电视的盒子多半是换刷新率时 HDMI 断了一下
            SoundOutputKind.OTHER -> hdmiPlugged == true || waiting?.isActive == true
            else -> false
        }
        if (fromHdmi) return waitForHdmi()
        leaving?.cancel()
        onLost(SoundLoss.HEADPHONES)
    }

    fun onOutput(current: SoundOutput) {
        if (current == output) return
        outputBefore = output
        outputChangedAt = now()
        output = current
    }

    /** [removed] 断开了。声音正从它那里出来时停下；换到别的设备的通知可能先到，刚换走的也算。 */
    fun onRemoved(removed: SoundOutput) {
        val inUse = removed == output || (removed == outputBefore && now() - outputChangedAt < JUST_CHANGED_MS)
        if (!removed.isPersonal || !inUse) return
        leaving?.cancel()
        leaving = scope.launch {
            delay(SWITCH_GRACE_MS)
            if (!hasPersonal()) onLost(SoundLoss.HEADPHONES)
        }
    }

    fun onHdmi(plugged: Boolean) {
        val before = hdmiPlugged
        hdmiPlugged = plugged
        if (plugged) {
            stopWaiting()
        } else if (before == true) {
            waitForHdmi()
        }
    }

    /** 离开播放页后可能换过设备，回来时重新认。 */
    fun forget() {
        stopWaiting()
        leaving?.cancel()
        hdmiPlugged = null
    }

    private fun stopWaiting() {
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
        const val JUST_CHANGED_MS = 2_000L
        const val SWITCH_GRACE_MS = 500L
    }
}
