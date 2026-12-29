package io.github.gladtbam.koi.player.engine

import io.github.gladtbam.koi.core.model.SecondarySubtitlePosition

/** 字幕在画面上占的矩形，按视频画面的比例：左上角是 (0, 0)，右下角是 (1, 1)。 */
data class SubtitleBox(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val centerY: Float get() = (top + bottom) / 2

    fun union(other: SubtitleBox): SubtitleBox = SubtitleBox(
        minOf(left, other.left),
        minOf(top, other.top),
        maxOf(right, other.right),
        maxOf(bottom, other.bottom),
    )

    fun overlaps(other: SubtitleBox): Boolean =
        left < other.right && other.left < right && top < other.bottom && other.top < bottom
}

/**
 * 一条字幕此刻在画面上的范围，按上下两半分开：[bottom] 是中线以下的部分（一般是对白），
 * [top] 是中线以上的部分（注释、特效字、放在上面的对白）。没有内容的一半为 null。
 */
data class SubtitleLayout(val top: SubtitleBox? = null, val bottom: SubtitleBox? = null) {

    val isEmpty: Boolean get() = top == null && bottom == null

    fun union(other: SubtitleLayout): SubtitleLayout =
        SubtitleLayout(top.unionOrNull(other.top), bottom.unionOrNull(other.bottom))

    companion object {
        val EMPTY = SubtitleLayout()

        /** 按每块的中心在中线上下分成两半。 */
        fun of(boxes: Iterable<SubtitleBox>): SubtitleLayout {
            var top: SubtitleBox? = null
            var bottom: SubtitleBox? = null
            for (box in boxes) {
                if (box.centerY < HALF) top = top.unionOrNull(box) else bottom = bottom.unionOrNull(box)
            }
            return SubtitleLayout(top, bottom)
        }

        /** 中心在这条线以上的算上半。 */
        const val HALF = 0.5f

        private fun SubtitleBox?.unionOrNull(other: SubtitleBox?): SubtitleBox? = when {
            this == null -> other
            other == null -> this
            else -> union(other)
        }
    }
}

/** 两条字幕的上半、下半各往下挪多少（画面高度的比例，负数往上挪）。 */
data class SubtitleShifts(
    val primaryTop: Float = 0f,
    val primaryBottom: Float = 0f,
    val secondaryTop: Float = 0f,
    val secondaryBottom: Float = 0f,
) {
    companion object {
        val ZERO = SubtitleShifts()
    }
}

/**
 * 字幕怎么摆：两条字幕同时显示时按 [SecondarySubtitlePosition] 摆开；控制栏打开时，
 * 下半的字幕整体移到控制栏上方（[shifts] 的 bottomLimit）。
 *
 * libass 画的字幕和 Media3 画的字幕在两个地方显示，两边都用这里的规则、拿同样的原始位置来算，
 * 各自只挪自己画的那部分，结果才对得上。
 */
object SubtitlePlacement {

    /** 两条字幕之间留的空隙。 */
    const val GAP = 0.01f

    /** 挪到顶部时离画面上边的距离。 */
    const val TOP_MARGIN = 0.04f

    /**
     * 两条字幕上半、下半各挪多少。[bottomLimit] 是下半字幕的底边最低能到哪（画面高度的比例）：
     * 控制栏打开时是控制栏上边缘的位置，下半的字幕整体上移让开；没有遮挡时为 1。
     */
    fun shifts(
        primary: SubtitleLayout,
        secondary: SubtitleLayout,
        position: SecondarySubtitlePosition,
        bottomLimit: Float = NO_LIMIT,
    ): SubtitleShifts = keepAbove(arrange(primary, secondary, position), primary, secondary, position, bottomLimit)

    /** 下半的字幕没有遮挡、不用上移时的 bottomLimit。 */
    const val NO_LIMIT = 1f

    private fun arrange(
        primary: SubtitleLayout,
        secondary: SubtitleLayout,
        position: SecondarySubtitlePosition,
    ): SubtitleShifts {
        if (secondary.isEmpty) return SubtitleShifts.ZERO
        // 上半：只在撞上时把第二条挪到第一条下面
        val secondaryTop = avoidDown(secondary.top, primary.top)
        val p = primary.bottom
        val s = secondary.bottom
        return when (position) {
            SecondarySubtitlePosition.AVOID ->
                SubtitleShifts(
                    secondaryTop = secondaryTop,
                    secondaryBottom = if (p != null && s != null && s.overlaps(p)) above(s, p) else 0f,
                )
            SecondarySubtitlePosition.ABOVE ->
                SubtitleShifts(
                    secondaryTop = secondaryTop,
                    secondaryBottom = if (p != null && s != null) above(s, p) else 0f,
                )
            SecondarySubtitlePosition.BELOW -> {
                if (p == null || s == null) return SubtitleShifts(secondaryTop = secondaryTop)
                // 两条叠成一摞，底边放在两条里更低的那个位置：第二条在下，第一条紧贴在它上方
                val blockBottom = maxOf(p.bottom, s.bottom)
                val secondaryBottom = blockBottom - s.bottom
                val primaryBottom = (s.top + secondaryBottom - GAP) - p.bottom
                SubtitleShifts(
                    primaryBottom = primaryBottom,
                    secondaryTop = secondaryTop,
                    secondaryBottom = secondaryBottom,
                )
            }
            SecondarySubtitlePosition.TOP -> {
                if (s == null) return SubtitleShifts(secondaryTop = secondaryTop)
                // 挪到顶部，第一条上面也有字时放在它下面；第二条自己上半的字也让开
                var targetTop = TOP_MARGIN
                primary.top?.let { targetTop = maxOf(targetTop, it.bottom + GAP) }
                secondary.top?.let { targetTop = maxOf(targetTop, it.bottom + secondaryTop + GAP) }
                SubtitleShifts(secondaryTop = secondaryTop, secondaryBottom = targetTop - s.top)
            }
        }
    }

    /**
     * 下半的字幕底边超过 [limit] 时一起上移，两条之间的相对位置不变。
     * 第二条的对白挪到了画面顶部时（[SecondarySubtitlePosition.TOP]），它已经不在下面，只移第一条。
     */
    private fun keepAbove(
        shifts: SubtitleShifts,
        primary: SubtitleLayout,
        secondary: SubtitleLayout,
        position: SecondarySubtitlePosition,
        limit: Float,
    ): SubtitleShifts {
        if (limit >= NO_LIMIT) return shifts
        val secondaryBottom = secondary.bottom?.takeIf { position != SecondarySubtitlePosition.TOP }
        val moveSecondary = secondaryBottom != null
        val lowest = listOfNotNull(
            primary.bottom?.let { it.bottom + shifts.primaryBottom },
            secondaryBottom?.let { it.bottom + shifts.secondaryBottom },
        ).maxOrNull() ?: return shifts
        val over = lowest - (limit - GAP)
        if (over <= 0f) return shifts
        return shifts.copy(
            primaryBottom = if (primary.bottom != null) shifts.primaryBottom - over else shifts.primaryBottom,
            secondaryBottom = if (moveSecondary) shifts.secondaryBottom - over else shifts.secondaryBottom,
        )
    }

    /** 把 [moving] 挪到 [fixed] 上方要往下挪多少（一般是负数）。 */
    private fun above(moving: SubtitleBox, fixed: SubtitleBox): Float = (fixed.top - GAP) - moving.bottom

    /** 上半撞上时，把 [moving] 挪到 [fixed] 下方。 */
    private fun avoidDown(moving: SubtitleBox?, fixed: SubtitleBox?): Float =
        if (moving != null && fixed != null && moving.overlaps(fixed)) (fixed.bottom + GAP) - moving.top else 0f
}
