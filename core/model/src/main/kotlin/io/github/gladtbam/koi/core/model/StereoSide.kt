package io.github.gladtbam.koi.core.model

import kotlinx.serialization.Serializable

/** 立体声音轨听哪一边：有些双语片把两种语言分别放在左右声道，一起放就混在一起了。 */
@Serializable
enum class StereoSide {
    BOTH,
    LEFT,
    RIGHT,
}
