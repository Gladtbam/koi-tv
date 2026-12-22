package io.github.gladtbam.koi.core.model

import kotlinx.serialization.Serializable

/** 对白增强：多声道音轨混成立体声时，中置声道（对白）比其他声道多抬高多少。 */
@Serializable
enum class DialogueBoost {
    OFF,
    LOW,
    MEDIUM,
    HIGH,
}
