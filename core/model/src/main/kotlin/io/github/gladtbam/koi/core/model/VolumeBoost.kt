package io.github.gladtbam.koi.core.model

/** 音量增强的分贝数：0 是原来的音量，只能往上提。 */
object VolumeBoost {
    const val STEP_DB = 3
    const val MAX_DB = 12

    /** 从 [db] 起往上（[steps] 为正）或往下调几档。 */
    fun stepped(db: Int, steps: Int): Int = (db + steps * STEP_DB).coerceIn(0, MAX_DB)
}
