package io.github.gladtbam.koi.player.engine

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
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

/** 声音从哪个设备出来：现在是哪个，有哪些可以选，用户选了哪个。在主线程上用。 */
interface SoundOutputChoice {
    /** 声音正从哪个设备出来。还没出过声音时是 [SoundOutput.UNKNOWN]。 */
    val current: StateFlow<SoundOutput>

    /** 现在接着的、可以选的。 */
    val connected: StateFlow<List<SoundOutput>>

    /** 用户选的，null 是由系统决定。退出 Koi 之前都用它；它断开时由系统决定，再接上时仍用它。 */
    val chosen: StateFlow<SoundOutput?>

    fun choose(output: SoundOutput?)
}

/**
 * 系统接着几个输出设备时，只有正在出声的 AudioTrack 知道用的是哪个，所以问它；换设备（连上蓝牙音箱、拔掉 HDMI）时
 * 它也会通知。所有播放器共用一个：记着上一次的，下一集一开始就用得对。
 */
@OptIn(UnstableApi::class)
internal class SoundOutputs(private val context: Context) : SoundOutputChoice {
    private val _current = MutableStateFlow(SoundOutput.UNKNOWN)
    override val current: StateFlow<SoundOutput> = _current.asStateFlow()

    private val _connected = MutableStateFlow(emptyList<SoundOutput>())
    override val connected: StateFlow<List<SoundOutput>> = _connected.asStateFlow()

    private val _chosen = MutableStateFlow<SoundOutput?>(null)
    override val chosen: StateFlow<SoundOutput?> = _chosen.asStateFlow()

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    /** [connected] 里的各是系统的哪个设备。在播放线程上也读。 */

    @Volatile
    private var devices = emptyMap<SoundOutput, AudioDeviceInfo>()
    private var listening = false
    private val followers = mutableSetOf<() -> Unit>()
    private val forcing = OutputForcing()

    /** 按原来的精度输出开不了的，见 [FullDepthAudio]。 */
    val fullDepthRefusals = OutputRefusals { _chosen.value.takeIf { chosenDevice != null } ?: _current.value }

    /** 选的这个设备上直通开不了，见 [ChosenOutputSink]。 */
    private val passthroughRefusals = OutputRefusals { _chosen.value ?: SoundOutput.UNKNOWN }

    /** 用户选的设备；没选、没接着时为 null，由系统决定。 */
    val chosenDevice: AudioDeviceInfo? get() = _chosen.value?.let(devices::get)

    /** 要告诉系统用的设备，见 [OutputForcing]；为 null 时由系统决定。 */
    val forcedDevice: AudioDeviceInfo? get() = chosenDevice?.takeIf { forcing.forced }

    override fun choose(output: SoundOutput?) {
        if (output == _chosen.value) return
        _chosen.value = output
        forcing.onChosen(output, _current.value)
        passthroughRefusals.clear()
        followers.forEach { it() }
    }

    /**
     * 告诉了系统用哪个设备时，[mimeType] 能不能在它上面直通。Media3 在电视上问到的是系统默认的那个设备，
     * 按它直通的话，声音会断一下再改成解码，或者放不出来。
     */
    fun allowsPassthrough(mimeType: String?): Boolean {
        val device = forcedDevice ?: return true
        return !passthroughRefusals.isRefused && passesThrough(mimeType, device.encodings)
    }

    /** 直通开不了。没有告诉系统用哪个设备时不归这里管，返回 false。 */
    fun refusePassthrough(): Boolean {
        if (forcedDevice == null || passthroughRefusals.isRefused) return false
        passthroughRefusals.add()
        return true
    }

    /** [forcedDevice] 可能变了时调用 [onChange]，直到 [unfollow]。 */
    fun follow(onChange: () -> Unit) {
        listen()
        followers += onChange
    }

    fun unfollow(onChange: () -> Unit) {
        followers -= onChange
    }

    /** 开始留意接着哪些设备，之后一直开着。 */
    private fun listen() {
        val audio = context.getSystemService(AudioManager::class.java)
        if (listening || audio == null) return
        listening = true
        val callback = object : AudioDeviceCallback() {
            // 注册后马上会来一次，带着已经接着的
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = onDevicesChanged(audio)

            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = onDevicesChanged(audio)
        }
        audio.registerAudioDeviceCallback(callback, mainHandler)
    }

    private fun onDevicesChanged(audio: AudioManager) {
        val all = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
        val known = devices.keys
        devices = selectable(all, AudioDeviceInfo::getType, ::soundOutput)
        _connected.value = devices.keys.toList()
        // 第一次来的是本来就接着的，不算变了
        if (known.isNotEmpty() && known != devices.keys) {
            // 系统默认的可能就是选的那个了（蓝牙断开了），以前开不了的也可能开得了了：都重新来。声音要是去了别处，马上会通知
            forcing.release()
            passthroughRefusals.clear()
            fullDepthRefusals.clear()
        }
        followers.forEach { it() }
        // 系统没有换到选的设备上时不会通知，过一会儿看看
        mainHandler.removeCallbacks(checkForcing)
        mainHandler.postDelayed(checkForcing, SETTLE_MS)
    }

    private val checkForcing = Runnable {
        if (forcing.onChanged(_chosen.value, _current.value, chosenDevice != null)) followers.forEach { it() }
    }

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
        mainHandler.post(checkForcing)
    }
}

/** 接上、断开设备后，系统这么久才换好。 */
private const val SETTLE_MS = 1_000L

/**
 * 要不要告诉系统从用户选的设备出声。声音本来就从它出来时不用：Android 13 以前，告诉系统会让正在直通的输出重开一次，
 * 之后可能不再直通。声音去了别处（连上了蓝牙音箱）才告诉，告诉过以后接着用，免得每换一集都先从别处响一下，
 * 接上或断开了设备再重新看。
 */
internal class OutputForcing {
    @Volatile
    var forced = false
        private set

    fun onChosen(chosen: SoundOutput?, current: SoundOutput) {
        forced = chosen != null && chosen != current
    }

    /** 接上或断开了设备：系统默认的可能变了，先由系统决定。 */
    fun release() {
        forced = false
    }

    /** 声音从 [current] 出来。要改成告诉系统时返回 true。 */
    fun onChanged(chosen: SoundOutput?, current: SoundOutput, connected: Boolean): Boolean {
        if (forced || chosen == null || !connected || chosen == current) return false
        forced = true
        return true
    }
}

/**
 * [devices] 里可以选的，同一个设备有几种连接方式时只留第一种。不列只能通话的（蓝牙耳机的通话模式、听筒），
 * 和不认识的：里面有虚拟的设备，选了就没有声音。
 */
internal fun <D> selectable(devices: List<D>, type: (D) -> Int, output: (D) -> SoundOutput): Map<SoundOutput, D> =
    devices.filter { type(it) !in FOR_CALLS }
        .map { output(it) to it }
        .filter { (output, _) -> output.kind != SoundOutputKind.OTHER }
        .distinctBy { (output, _) -> output }
        .sortedBy { (output, _) -> output.kind }
        .toMap()

private val FOR_CALLS = setOf(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BUILTIN_EARPIECE)

/**
 * 让一个播放器从用户选的设备出声，[use] 把它交给播放器；null 是由系统决定。
 * 设备能直通哪些格式各不相同，换了以后要重新选一次轨道，也由 [use] 做。
 */
internal class SoundOutputFollower(private val outputs: SoundOutputs, private val use: (AudioDeviceInfo?) -> Unit) {
    private var used: AudioDeviceInfo? = null
    private val update = {
        val device = outputs.forcedDevice
        // 断开再接上的是新的设备，编号不同
        if (device?.id != used?.id) {
            used = device
            use(device)
        }
    }

    fun start() {
        outputs.follow(update)
        update()
    }

    fun release() = outputs.unfollow(update)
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
