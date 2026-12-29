package io.github.gladtbam.koi.feature.player

/**
 * 用方向键快进快退：按一下走一步（默认 10 秒，见 SeekSeconds）；按住不放时逐级加速，每步变成 3 倍、6 倍。
 *
 * 按住时系统大约每 50 毫秒重复一次按键，每 [REPEATS_PER_STEP] 次才走一步，免得一下子跳太远。
 */
internal object SeekSteps {

    private const val REPEATS_PER_STEP = 4
    private const val MEDIUM_FACTOR = 3
    private const val LONG_FACTOR = 6

    /** 按住约 1 秒后加到 3 倍，约 3 秒后加到 6 倍。 */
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

    /** 这次按键走多远，[baseMillis] 是按一下走的；返回 null 表示这次重复不走。 */
    fun stepMillis(repeatCount: Int, baseMillis: Long): Long? = when {
        repeatCount == 0 -> baseMillis
        repeatCount % REPEATS_PER_STEP != 0 -> null
        repeatCount < MEDIUM_FROM_REPEAT -> baseMillis
        repeatCount < LONG_FROM_REPEAT -> baseMillis * MEDIUM_FACTOR
        else -> baseMillis * LONG_FACTOR
    }

    /** 从 [fromMillis] 前进或后退一步后的位置，限制在片子范围内。[durationMillis] 不知道时传 null。 */
    fun target(fromMillis: Long, stepMillis: Long, forward: Boolean, durationMillis: Long?): Long {
        val raw = if (forward) fromMillis + stepMillis else fromMillis - stepMillis
        return raw.coerceIn(0, durationMillis?.takeIf { it > 0 }?.let(::lastPosition) ?: Long.MAX_VALUE)
    }

    /** 进度条宽 [width]，点在 [x] 处是哪个位置。 */
    fun positionAt(x: Float, width: Int, durationMillis: Long): Long = if (width <= 0) {
        0
    } else {
        (durationMillis * (x / width).coerceIn(0f, 1f).toDouble()).toLong().coerceAtMost(lastPosition(durationMillis))
    }

    private fun lastPosition(durationMillis: Long): Long = (durationMillis - END_MARGIN_MS).coerceAtLeast(0)
}
