package io.github.gladtbam.koi.core.ui

import android.animation.ValueAnimator
import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/**
 * 按住方向键时让列表匀速滚动。
 *
 * 系统在按住时每 50 毫秒重复一次按键，焦点一秒走 20 行，卡片来不及排好，画面一停一跳，焦点常在屏幕外面。
 * 这里等画面快跟上了才让焦点走下一步（[onKey]），滚动的速度也有上限（[paced]），画面匀速往前走。只按一下时不变。
 *
 * [now] 是单调递增的毫秒数；[animated] 为 false 是系统里关掉了动画。只在主线程上用。
 */
class HeldScrolling(
    private val animated: () -> Boolean = ValueAnimator::areAnimatorsEnabled,
    private val now: () -> Long = SystemClock::uptimeMillis,
) {

    /** 正按着方向键不放。 */
    var isHeld by mutableStateOf(false)
        private set

    /** 上次按的是往下或往右。 */
    private var forward = true

    /** 限制滚动的速度。松开后把剩下的一段滚完也要限制，不然会突然加速；到下次按键为止。 */
    private var limited = false

    /** 上次让焦点走一步的时间。 */
    private var movedAt = 0L

    /** 列表上次报告还差多远的时间。滚动时每一帧都报告。 */
    private var scrolledAt = Long.MIN_VALUE

    /** 还差得远的那个列表，用它的长度认：竖着滚的是整页，横着滚的是一行，同时各滚各的。 */
    private var behind: Float? = null

    /** 收到一次按键。返回 true 时丢掉这一次，不让焦点动。 */
    fun onKey(keyCode: Int, down: Boolean, repeatCount: Int): Boolean {
        if (keyCode !in DIRECTIONS) {
            // 按了确认键：接着打开的面板是另一个窗口，在那里按住不经过这里，不能还限制着
            if (down) limited = false
            return false
        }
        isHeld = down && repeatCount > 0
        if (!down) return false
        forward = keyCode == KeyEvent.KEYCODE_DPAD_DOWN || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
        val time = now()
        if (isHeld) {
            limited = true
            val waited = time - movedAt
            val scrolling = scrolledAt > movedAt && time - scrolledAt < STOPPED_MS
            val ready = if (scrolling) behind == null || waited >= MAX_WAIT_MS else waited >= STEP_MS
            if (!ready) return true
        } else {
            limited = false
        }
        movedAt = time
        behind = null
        return false
    }

    /**
     * 和 [spec] 滚到同样的位置，按住方向键时限制速度。[density] 是一个 dp 有多少像素。
     *
     * 一行很高的竖向网格传 [rowHeight]（一行连同间距的像素数）：按住时焦点停得靠前一些，
     * 轮到焦点走下一步时，下一行总是已经排出来了。
     */
    @OptIn(ExperimentalFoundationApi::class)
    fun paced(spec: BringIntoViewSpec, density: Float, rowHeight: (() -> Int)? = null) = object : BringIntoViewSpec {
        // Compose 滚动的每一帧都重新问还差多远，按弹簧往那里拉：一直回答差同样远，速度就稳定在 [speed]
        override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
            if (!isHeld && now() - movedAt > SETTLED_MS) limited = false
            val speed = (size * ITEMS_PER_SECOND).coerceIn(MIN_SPEED.value * density, MAX_SPEED.value * density)
            val pull = 2 * speed / SPRING_FREQUENCY
            // 提前一次按键的时间放行，速度才不会掉下来
            val near = pull + speed * REPEAT_MS / 1000
            var distance = spec.calculateScrollDistance(offset, size, containerSize)
            if (limited && rowHeight != null) {
                val room = near + ROOM.value * density
                distance = withRoom(offset, offset - distance, room, containerSize - size, containerSize - rowHeight())
            }
            scrolledAt = now()
            if (abs(distance) > near) {
                behind = containerSize
            } else if (behind == containerSize) {
                behind = null
            }
            // 关掉动画后只滚一次就停，不会一帧一帧接着滚，限制了就到不了
            return if (limited && animated()) distance.coerceIn(-pull, pull) else distance
        }
    }

    /**
     * 按住时到 [usual] 还差多远，[offset] 是现在的位置。往下时 [usual] 再靠上一些，让它离 [nextRowFits]
     * （下一行刚好开始露出来的位置）有 [room]；往上时离顶端有 [room]，但不超过 [lowest]。
     * 松开后如果已经滚过了 [usual]，停在那里，不往回滚。
     */
    private fun withRoom(offset: Float, usual: Float, room: Float, lowest: Float, nextRowFits: Float): Float {
        val target = if (forward) {
            minOf(usual, (nextRowFits - room).coerceAtLeast(0f))
        } else {
            maxOf(usual, minOf(room, lowest))
        }
        return when {
            isHeld -> offset - target
            offset in minOf(usual, target)..maxOf(usual, target) -> 0f
            else -> offset - usual
        }
    }

    private companion object {
        val DIRECTIONS = setOf(
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
        )

        /** 系统重复按键的间隔。 */
        const val REPEAT_MS = 50

        /** 不用滚动时，焦点每一步至少隔这么久。 */
        const val STEP_MS = 90

        /** 这么久没有报告，滚动就是停了：到了头，或者列表换了内容。 */
        const val STOPPED_MS = 60

        /** 松开这么久以后，剩下的一段早就滚完了。 */
        const val SETTLED_MS = 2_000

        /** 滚动一直跟不上时，最多等这么久。 */
        const val MAX_WAIT_MS = 400

        /** 一秒最多滚过这么多项。行很矮的列表滚得慢一些，看得清。 */
        const val ITEMS_PER_SECOND = 16
        val MIN_SPEED = 600.dp

        /** 两行之间的间距，再加一点余量。 */
        val ROOM = 20.dp
        val MAX_SPEED = 1800.dp

        /** Compose 滚动用的弹簧的固有频率，刚度 1500（Spring.StiffnessMedium）的平方根。 */
        const val SPRING_FREQUENCY = 38.73f
    }
}

val LocalHeldScrolling = staticCompositionLocalOf { HeldScrolling() }

/** 里面的列表都按 [held] 限制速度滚动。[held] 要先收到每一次按键。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ProvideHeldScrolling(held: HeldScrolling, content: @Composable () -> Unit) {
    val spec = LocalBringIntoViewSpec.current
    CompositionLocalProvider(LocalHeldScrolling provides held, LocalUsualBringIntoViewSpec provides spec) {
        CompositionLocalProvider(LocalBringIntoViewSpec provides spec.paced(), content)
    }
}

/** 没有限制速度的，电视上把获得焦点的那一项滚到三成高的地方。列表要自己加上参数时，用它再 [paced]。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun usualBringIntoViewSpec(): BringIntoViewSpec = LocalUsualBringIntoViewSpec.current ?: LocalBringIntoViewSpec.current

@OptIn(ExperimentalFoundationApi::class)
private val LocalUsualBringIntoViewSpec = staticCompositionLocalOf<BringIntoViewSpec?> { null }

/** 按住方向键时限制速度，见 [HeldScrolling]。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BringIntoViewSpec.paced(rowHeight: (() -> Int)? = null): BringIntoViewSpec {
    val held = LocalHeldScrolling.current
    val density = LocalDensity.current.density
    val currentRowHeight by rememberUpdatedState(rowHeight)
    return remember(held, this, density, rowHeight == null) {
        held.paced(this, density, if (rowHeight == null) null else ({ currentRowHeight?.invoke() ?: 0 }))
    }
}
