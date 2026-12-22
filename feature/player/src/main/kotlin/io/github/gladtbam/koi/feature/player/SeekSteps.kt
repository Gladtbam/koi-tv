package io.github.gladtbam.koi.feature.player

/**
 * 用方向键快进快退：按一下 10 秒；按住不放时逐级加速，10 秒、30 秒、60 秒一步。
 *
 * 按住时系统大约每 50 毫秒重复一次按键，每 [REPEATS_PER_STEP] 次才走一步，免得一下子跳太远。
 */
internal object SeekSteps {

    /** 控制栏上的后退、前进按钮，手机遥控、耳机和语音的“快退”“快进”跳多少。 */
    const val JUMP_BACK_MS = 10_000L
    const val JUMP_FORWARD_MS = 30_000L

    private const val REPEATS_PER_STEP = 4
    private const val SHORT_STEP_MS = 10_000L
    private const val MEDIUM_STEP_MS = 30_000L
    private const val LONG_STEP_MS = 60_000L

    /** 按住约 1 秒后加到 30 秒一步，约 3 秒后加到 60 秒一步。 */
    private const val MEDIUM_FROM_REPEAT = 20
    private const val LONG_FROM_REPEAT = 60

    /** 跳到片尾前留一点，免得一跳就直接播完退出。 */
    private const val END_MARGIN_MS = 1_000L

    /** 一大步是片长的这么多 %，最多 [BIG_STEP_MAX_MS]，照 Kodi 的默认。 */
    private const val BIG_STEP_PERCENT = 10
    private const val BIG_STEP_MAX_MS = 600_000L

    /** 上下键没有章节时走的一大步：片长的 10%，最多 10 分钟。片长不知道时按 10 分钟。 */
    fun bigStepMillis(durationMillis: Long?): Long {
        val duration = durationMillis?.takeIf { it > 0 } ?: return BIG_STEP_MAX_MS
        return (duration * BIG_STEP_PERCENT / 100).coerceAtMost(BIG_STEP_MAX_MS)
    }

    /** 这次按键走多远；返回 null 表示这次重复不走。 */
    fun stepMillis(repeatCount: Int): Long? = when {
        repeatCount == 0 -> SHORT_STEP_MS
        repeatCount % REPEATS_PER_STEP != 0 -> null
        repeatCount < MEDIUM_FROM_REPEAT -> SHORT_STEP_MS
        repeatCount < LONG_FROM_REPEAT -> MEDIUM_STEP_MS
        else -> LONG_STEP_MS
    }

    /** 从 [fromMillis] 前进或后退一步后的位置，限制在片子范围内。[durationMillis] 不知道时传 null。 */
    fun target(fromMillis: Long, stepMillis: Long, forward: Boolean, durationMillis: Long?): Long {
        val raw = if (forward) fromMillis + stepMillis else fromMillis - stepMillis
        val max = durationMillis?.takeIf { it > 0 }?.let { (it - END_MARGIN_MS).coerceAtLeast(0) } ?: Long.MAX_VALUE
        return raw.coerceIn(0, max)
    }
}
