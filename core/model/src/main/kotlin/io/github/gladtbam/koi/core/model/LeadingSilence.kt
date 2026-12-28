package io.github.gladtbam.koi.core.model

/**
 * 开始播放、跳转后先送多久静音再出声。有些功放和回音壁收到声音后要反应一下，这段时间里的声音听不到；
 * 要多久各不相同，所以分几档。
 */
enum class LeadingSilence(val millis: Int) {
    OFF(0),
    HALF_SECOND(500),
    ONE_SECOND(1_000),
    TWO_SECONDS(2_000),
}
