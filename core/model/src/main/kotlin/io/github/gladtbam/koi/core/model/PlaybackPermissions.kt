package io.github.gladtbam.koi.core.model

import kotlinx.serialization.Serializable

/**
 * 账号让服务器处理播放的三项权限，对应服务器用户设置里的“允许转封装”“允许视频转码”“允许音频转码”。
 *
 * 判断用的是服务器实际的规则（Jellyfin 的 MediaInfoHelper 和 TranscodeManager），见 [allowsServerStream]。
 */
@Serializable
data class PlaybackPermissions(
    /** 转封装：视频、音频都不重新编码，只换容器。 */
    val remux: Boolean,
    val videoTranscoding: Boolean,
    val audioTranscoding: Boolean,
) {
    companion object {
        val ALL = PlaybackPermissions(remux = true, videoTranscoding = true, audioTranscoding = true)
        val NONE = PlaybackPermissions(remux = false, videoTranscoding = false, audioTranscoding = false)
    }
}

/**
 * 服务器肯不肯给这次的流。[reencodeVideo] 为 true 表示视频要重新编码，这时必须有“视频转码”；
 * 视频原样复制（只换容器、合并外挂音轨、只转音频）时，三项有任意一项服务器就给。
 * 对视频来说，“音频转码”和“转封装”服务器并不单独检查。
 *
 * 还没读到权限（null）时当作允许，真不允许时服务器会拒绝。
 */
fun PlaybackPermissions?.allowsServerStream(reencodeVideo: Boolean): Boolean = when {
    this == null -> true
    reencodeVideo -> videoTranscoding
    else -> remux || videoTranscoding || audioTranscoding
}
