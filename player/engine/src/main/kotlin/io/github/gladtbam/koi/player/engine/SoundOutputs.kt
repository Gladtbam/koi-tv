package io.github.gladtbam.koi.player.engine

import android.media.AudioDeviceInfo
import android.media.AudioRouting
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.util.BackgroundExecutor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioOutput
import androidx.media3.exoplayer.audio.AudioOutputProvider
import androidx.media3.exoplayer.audio.AudioTrackAudioOutput
import androidx.media3.exoplayer.audio.ForwardingAudioOutputProvider
import io.github.gladtbam.koi.core.model.SoundOutput
import io.github.gladtbam.koi.core.model.SoundOutputKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 声音正从哪个设备出来。系统接着几个输出设备时，只有正在出声的 AudioTrack 知道用的是哪个，所以问它；
 * 换设备（连上蓝牙音箱、拔掉 HDMI）时它也会通知。所有播放器共用一个：记着上一次的，下一集一开始就用得对。
 */
@OptIn(UnstableApi::class)
internal class SoundOutputs {
    private val _current = MutableStateFlow(SoundOutput.UNKNOWN)
    val current: StateFlow<SoundOutput> = _current.asStateFlow()

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    /** [provider] 每开一个 AudioTrack 都盯着它换设备。 */
    fun watching(provider: AudioOutputProvider): AudioOutputProvider =
        object : ForwardingAudioOutputProvider(provider) {
            override fun getAudioOutput(config: AudioOutputProvider.OutputConfig): AudioOutput =
                super.getAudioOutput(config).also {
                    (it as? AudioTrackAudioOutput)?.let { output -> watch(output.audioTrack) }
                }
        }

    // 开始出声时也会通知一次。监听器跟着 AudioTrack 一起释放，不用另外取消
    private fun watch(track: AudioTrack) {
        track.addOnRoutingChangedListener(AudioRouting.OnRoutingChangedListener(::onRoutingChanged), mainHandler)
    }

    // 问系统可能要等一会儿，不在主线程上问，和 Media3 自己的做法一样
    private fun onRoutingChanged(routing: AudioRouting) = BackgroundExecutor.get().execute {
        // 停下来或者释放了的问不到，保持原来的
        routing.routedDevice?.let { _current.value = soundOutput(it) }
    }
}

/** 系统列出的设备 [device] 换成 Koi 记设置用的。 */
fun soundOutput(device: AudioDeviceInfo): SoundOutput =
    soundOutput(device.type, device.productName?.toString(), Build.MODEL)

/** [type] 是 AudioDeviceInfo 的类型。设备没有名字时系统给的 [name] 是这台电视的型号 [model]。 */
internal fun soundOutput(type: Int, name: String?, model: String): SoundOutput {
    val kind = when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE,
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE,
        -> SoundOutputKind.SPEAKER
        AudioDeviceInfo.TYPE_HDMI -> SoundOutputKind.HDMI
        AudioDeviceInfo.TYPE_HDMI_ARC, AudioDeviceInfo.TYPE_HDMI_EARC -> SoundOutputKind.ARC
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_HEARING_AID,
        AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_BLE_BROADCAST,
        -> SoundOutputKind.BLUETOOTH
        AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_ACCESSORY,
        -> SoundOutputKind.USB
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_LINE_ANALOG,
        AudioDeviceInfo.TYPE_AUX_LINE,
        -> SoundOutputKind.WIRED
        AudioDeviceInfo.TYPE_LINE_DIGITAL -> SoundOutputKind.DIGITAL
        else -> SoundOutputKind.OTHER
    }
    val named = kind == SoundOutputKind.BLUETOOTH || kind == SoundOutputKind.USB
    return SoundOutput(kind, name?.trim()?.takeIf { named && it.isNotEmpty() && it != model })
}
