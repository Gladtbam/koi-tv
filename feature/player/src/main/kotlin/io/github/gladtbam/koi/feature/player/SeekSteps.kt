package io.github.gladtbam.koi.feature.player

/**
 * 用方向键快进快退：按一下 10 秒；按住不放时逐级加速，10 秒、30 秒、60 秒一步。
 *
 * 按住时系统大约每 50 毫秒重复一次按键，每 [REPEATS_PER_STEP] 次才走一步，免得一下子跳太远。
 */
internal object SeekSteps {

    private const val REPEATS_PER_STEP = 4
    private const val SHORT_STEP_MS = 10_000L
    private const val MEDIUM_STEP_MS = 30_000L
    private const val LONG_STEP_MS = 60_000L

    /** 按住约 1 秒后加到 30 秒一步，约 3 秒后加到 60 秒一步。 */
    private const val MEDIUM_FROM_REPEAT = 20
    private const val LONG_FROM_REPEAT = 60

    /** 跳到片尾前留一点，免得一跳就直接播完退出。 */
    private const val END_MARGIN_MS = 1_000L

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
