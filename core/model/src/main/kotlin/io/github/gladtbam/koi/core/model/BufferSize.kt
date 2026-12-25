package io.github.gladtbam.koi.core.model

import kotlinx.serialization.Serializable

/** 播放时提前下载多少。每一档实际多少 MB 看设备，见 player:engine 的 `bufferSizes`。 */
@Serializable
enum class BufferSize {
    AUTO,
    LARGE,
    MAX,
}
