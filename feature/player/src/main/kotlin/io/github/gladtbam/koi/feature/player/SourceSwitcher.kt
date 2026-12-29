package io.github.gladtbam.koi.feature.player

import androidx.media3.common.Player
import io.github.gladtbam.koi.core.data.PlaybackMemoryRepository
import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerVideo
import io.github.gladtbam.koi.core.model.StreamQuality
import io.github.gladtbam.koi.core.model.VideoDecoding
import io.github.gladtbam.koi.player.engine.TrackMatch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 播放中换一种方式接着播：换画质、换解码方式、换要请服务器转的音轨，以及播放器播不下去时换一种。
 *
 * 问服务器要等一会儿，这期间原来的播放器还在播；同时只等一个，后来的连同还没换好的一起重新换，换不成时退回原来的。
 * 只在主线程上用。
 */
internal class SourceSwitcher(
    private val stage: PlayerStage,
    private val scope: CoroutineScope,
    private val applicationScope: CoroutineScope,
    private val memory: PlaybackMemoryRepository,
    private val sources: SourceChooser,
    private val plans: PlayPlans,
    private val choices: TrackChoices,
    private val notices: NoticeBoard,
    private val host: Host,
) {
    /** 播放页要提供的。 */
    interface Host {
        /** 服务器的轨道对应到现在的播放器里的哪条。 */
        val trackMatch: TrackMatch

        /** 现在播的音轨，音轨放不了时为 null。 */
        fun currentAudio(): Int?

        /** 选的音轨，放不了时也算。 */
        fun chosenAudio(): Int?

        fun currentSubtitle(): Int?

        fun currentSecondary(): Int?

        /** 在现在的播放器上换音轨。 */
        fun applyAudio(index: Int?)

        /**
         * 放掉现在的播放器，从它的位置按 [choice] 接着播，音轨用 [audioIndex]。
         * 真正要换的那一刻才取位置、[subtitle] 和 [secondary]。
         */
        suspend fun replacePlayer(
            choice: SourceChoice.Ready,
            audioIndex: Int?,
            subtitle: () -> Int?,
            secondary: () -> Int?,
        )

        suspend fun expireSession()
    }

    /** 正在换的那一次。[onlyQuality]：只是为了换画质，没有别的要换。 */
    private class Request(
        val audioIndex: Int?,
        val subtitle: () -> Int?,
        val secondary: () -> Int?,
        val onSuccess: () -> Unit,
        val onFailure: (ServerError) -> Unit,
        var onlyQuality: Boolean = false,
    )

    private var request: Request? = null
    private var job: Job? = null

    /** 选了画质，正在看要不要换播放器。 */
    private var qualityJob: Job? = null

    /** [job] 只是在换音轨。 */
    private var onlyAudio = false

    /** 正在换播放方式。 */
    val isSwitching: Boolean get() = job?.isActive == true

    /** 正在换的音轨，没在换时为 null。 */
    val pendingAudio: Int? get() = request?.audioIndex?.takeIf { isSwitching }

    /** 选了的音轨，还没换好时也是它。 */
    val chosenAudio: Int? get() = pendingAudio ?: host.chosenAudio()

    /** 还没换好的那一次（只换画质的不算）。这时又换了音轨、画质，要连同它一起重新换，不能把它丢了。 */
    private val pending: Request? get() = request?.takeIf { isSwitching && !it.onlyQuality }

    /**
     * 从当前位置换一种方式接着播，音轨换成 [audioIndex]、字幕换成 [subtitle] 和 [secondary]（默认不变）：
     * 重新判断能不能直接播放，不能就请服务器转码。拿到新地址再换播放器，调用 [onSuccess]；
     * 请求失败时旧的播放器不动，画质退回原来的，调用 [onFailure]。
     * 请求要等一会儿，这期间旧的播放器还在播、字幕也可能换了，位置和字幕都在换的那一刻才取。
     *
     * 上一次还没换好的，这次一起换：换好、换不成时要做的也接着做。比如刚下载的字幕、刚选的解码方式不会丢下不管；
     * 解码出错后正在改由服务器转码的，换不成时照样要改用软解或者报错，不会停在出错的播放器上。
     */
    fun switch(
        audioIndex: Int?,
        subtitle: () -> Int? = host::currentSubtitle,
        secondary: () -> Int? = host::currentSecondary,
        onSuccess: () -> Unit = {},
        onFailure: (ServerError) -> Unit = ::showError,
    ) {
        val replaced = pending?.takeIf { !onlyAudio }
        val request = Request(
            audioIndex,
            subtitle,
            secondary,
            onSuccess = {
                replaced?.onSuccess?.invoke()
                onSuccess()
            },
            onFailure = {
                onFailure(it)
                replaced?.onFailure?.invoke(it)
            },
        )
        start(request)
    }

    private fun start(next: Request) {
        val playing = stage.playing ?: return
        stage.update { it.copy(isBuffering = true) }
        qualityJob?.cancel()
        job?.cancel()
        onlyAudio = false
        request = next
        val audioIndex = next.audioIndex.forServer()
        job = scope.launch {
            when (val choice = sources.choose(playing.session, playing.id, plans.of(playing, audioIndex))) {
                is SourceChoice.Ready -> {
                    host.replacePlayer(choice, audioIndex, next.subtitle, next.secondary)
                    playing.qualityBeforeSwitch = null
                    playing.decodingChanged()
                    if (choice.reason != null) playing.forgetTranscodeError()
                    stage.update {
                        it.copy(
                            error = null,
                            serverStream = choice.serverStream,
                            quality = plans.currentQuality,
                            autoQuality = plans.loweredForBandwidth,
                        )
                    }
                    request = null
                    next.onSuccess()
                }
                is SourceChoice.Failed -> {
                    request = null
                    if (choice.error == ServerError.SESSION_EXPIRED) {
                        host.expireSession()
                    } else {
                        fallBack(playing, choice)
                        next.onFailure(choice.error)
                    }
                }
            }
        }
    }

    /** 没换成：画质、解码方式退回原来的，服务器转不了的音轨、画质不再给选。 */
    private fun fallBack(playing: PlayingItem, choice: SourceChoice.Failed) {
        playing.transcodeFailed(choice)
        if (choice.error == ServerError.TRANSCODE_NOT_ALLOWED && choice.fromServer) {
            plans.transcodeDenied(playing.session)
        }
        playing.qualityBeforeSwitch?.let { before ->
            plans.quality = before.quality
            playing.autoQuality = before.auto
        }
        playing.qualityBeforeSwitch = null
        playing.restoreDecoding()
        stage.update {
            it.copy(
                isBuffering = isBuffering,
                videoDecoding = playing.videoDecoding,
                quality = plans.currentQuality,
                autoQuality = plans.loweredForBandwidth,
                audioOptions = audioOptions(
                    playing.version,
                    host.trackMatch,
                    stage.isServerStream,
                    plans.canSwitchViaServer,
                ),
                qualityOptions = plans.qualityOptions(playing.version),
                transcodeAllowed = !playing.serverRefused,
            )
        }
    }

    /**
     * 出错后重试时要不要重新选播放方式。设备解不了、服务器当时又请求不到的，再请求一次，不然只会重复同样的错误；
     * 服务器转出来的 HEVC 出过错的，也要请求别的。直接播放本来能放、只是断了网或读取出错的（[interrupted]），照原样接着播。
     */
    fun retriesWithNewSource(interrupted: Boolean): Boolean {
        val playing = stage.playing ?: return false
        if (stage.isServerStream) return stage.source?.serverVideo == ServerVideo.HEVC && plans.avoidHevc
        return !interrupted && (playing.decodeFailure != null || playing.transcodeError != null)
    }

    /** 不换了，接着用现在的播放器。 */
    fun cancel() {
        qualityJob?.cancel()
        if (!isSwitching) return
        job?.cancel()
        stage.update { it.copy(isBuffering = isBuffering) }
    }

    /**
     * 文件里能播的音轨直接切换；直接播放时设备解不了的、外挂的音轨，以及转码时换音轨，
     * 都要请服务器重新转，从当前位置换一个播放器接着播。
     */
    fun selectAudio(index: Int) {
        val playing = stage.playing ?: return
        choices.audio(playing, index)
        val playable = !stage.isServerStream && host.trackMatch.audio[index]?.supported == true
        when {
            // 正在换画质、换解码方式：连同新选的音轨一起重新换
            (isSwitching || qualityJob?.isActive == true) &&
                !onlyAudio -> pending?.let { again(it, index) } ?: switch(index)
            playable -> {
                cancel()
                host.applyAudio(index)
            }
            // 换别的音轨还没换好，又选回正在播的这条
            index == selectedAudio(host.trackMatch) -> cancel()
            index.forServer() != null && !playing.serverRefused -> {
                switch(index)
                onlyAudio = true
            }
        }
    }

    /**
     * 换画质，从当前位置接着播。原来直接播放、换了以后也不超过上限时不用换播放器；
     * 服务器不肯转码时退回原来的画质并提示。
     */
    fun selectQuality(quality: StreamQuality) {
        val playing = stage.playing ?: return
        val previous = plans.currentQuality
        // 上一次还没换好时，退回去要退到真正在播的画质
        val switchingFrom = playing.qualityBeforeSwitch
        val before = switchingFrom
            ?: if (playing.originalOnly) {
                QualityChoice(null, null)
            } else {
                QualityChoice(
                    plans.quality,
                    playing.autoQuality,
                )
            }
        // 手动选了就不再按网速自动调整
        plans.qualityPicked = true
        playing.autoQuality = null
        playing.ignoresQuality = false
        notices.whenStarted = null
        plans.quality = quality
        stage.update { it.copy(quality = quality, autoQuality = false) }
        if (quality == previous) return
        val pending = pending
        if (switchingFrom?.current == quality && pending == null) {
            // 还没换好又选回来
            cancel()
            playing.qualityBeforeSwitch = null
            return
        }
        val audio = (if (pending != null) pending.audioIndex else host.chosenAudio()).forServer()
        cancel()
        playing.qualityBeforeSwitch = before
        qualityJob = scope.launch {
            val untouched = !stage.isServerStream && playing.decodeFailure == null && pending == null
            if (untouched && sources.playsDirectly(plans.of(playing, audio))) {
                playing.qualityBeforeSwitch = null
                return@launch
            }
            if (stage.playing !== playing) return@launch
            if (pending != null) {
                again(pending, audio)
            } else {
                switch(audio)
                request?.onlyQuality = true
            }
        }
    }

    /**
     * 换视频解码方式，从当前位置重新加载，这部剧以后都用它。
     * 之前解码出错、软解跟不上而改用服务器的，换了方式就重新试一次。服务器不肯转码时退回原来的方式。
     */
    fun selectDecoding(decoding: VideoDecoding) {
        val playing = stage.playing ?: return
        if (decoding == playing.videoDecoding) return
        val pending = pending
        playing.changeDecoding(decoding)
        notices.whenStarted = null
        stage.update { it.copy(videoDecoding = decoding) }
        switch(
            if (pending != null) pending.audioIndex else host.currentAudio(),
            pending?.subtitle ?: host::currentSubtitle,
            pending?.secondary ?: host::currentSecondary,
            // 连着换了几次的，记最后选的那个
            onSuccess = {
                applicationScope.launch {
                    memory.rememberVideoDecoding(playing.session, playing.group, playing.videoDecoding)
                }
            },
        )
    }

    /** 没换成：原来的播放器还在播，只提示一下，不挡住画面。 */
    fun showError(error: ServerError) {
        stage.update { it.copy(switchError = error) }
        notices.show(PlayerNotice.SWITCH_FAILED)
    }

    /** 还没换好的 [request] 重新换一次，音轨改成 [audioIndex]。 */
    private fun again(request: Request, audioIndex: Int?) =
        start(Request(audioIndex, request.subtitle, request.secondary, request.onSuccess, request.onFailure))

    private val isBuffering: Boolean get() = stage.player?.playbackState == Player.STATE_BUFFERING
}
