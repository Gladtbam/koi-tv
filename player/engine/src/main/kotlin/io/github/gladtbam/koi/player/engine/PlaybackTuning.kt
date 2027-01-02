package io.github.gladtbam.koi.player.engine

import io.github.gladtbam.koi.core.model.AudioDelays
import io.github.gladtbam.koi.core.model.AudioPassthrough
import io.github.gladtbam.koi.core.model.BufferSize
import io.github.gladtbam.koi.core.model.DialogueBoost
import io.github.gladtbam.koi.core.model.LeadingSilence
import io.github.gladtbam.koi.core.model.PcmChannels
import io.github.gladtbam.koi.core.model.SubtitleLook
import io.github.gladtbam.koi.core.model.SubtitleResolution

// 这两个类都不给默认值：普通播放页和投屏各自创建播放器，漏传一项应该编译不过，而不是悄悄不起作用

/** 设置里替设备档位做的决定，和声音怎么输出。开始播放时读一次，播放中不变。 */
data class PlaybackTuning(
    val subtitleResolution: SubtitleResolution,
    /** 这台设备没有选的那一档时按自动。 */
    val bufferSize: BufferSize,
    /** 直接播放时把视频提前下载到存储空间里，见 [VideoLoading.toStorage]。 */
    val bufferToStorage: Boolean,
    /** 放在哪个 U 盘或存储卡上，见 [VideoLoading.volumeId]。 */
    val bufferVolumeId: String?,
    /** 解码后的声音最多输出几个声道，直通和编成 AC-3 的不受影响。 */
    val pcmChannels: PcmChannels,
    /** 让哪些音频直通。 */
    val passthrough: AudioPassthrough,
    /** 把不能直通的多声道音轨转成杜比数字输出，设备不支持时不起作用。 */
    val dolbyDigital: Boolean,
    /** 高于 16 位的音轨按原来的精度输出，见 [FullDepthAudio]。 */
    val fullDepthAudio: Boolean,
    /** 开始播放、跳转后先送多久静音，见 [LeadingSilenceAudioSink]。 */
    val leadingSilence: LeadingSilence,
    /** 连着卡住几次时多攒一会儿再接着放，见 [RebufferPatience]。 */
    val longerRebuffer: Boolean,
)

/** 设置里播放中也能改的几项，创建播放器后换上，改了马上生效，见 [KoiPlayback.adjust]。 */
data class PlaybackAdjustments(
    val volumeLeveling: Boolean,
    val nightMode: Boolean,
    val dialogueBoost: DialogueBoost,
    val subtitleLook: SubtitleLook,
    val audioDelays: AudioDelays,
    /** 快进快退时停在附近的关键帧，见 [KoiPlayback.nearbyPosition]。 */
    val fasterSeeking: Boolean = false,
)
