package io.github.gladtbam.koi.feature.player

/**
 * 区分遥控器按键的按一下和长按。
 *
 * 有长按操作的键按下时先不执行：按住到系统发来第一次重复（约半秒）算长按，执行长按的操作；在那之前松开算按一下，
 * 松开时执行。没有长按操作的键照旧按下就执行，按住时的重复也交给按一下的操作（快退快进按住加速）。
 */
internal class KeyPressTracker {

    enum class Outcome {
        /** 现在就执行按一下的操作，按住的重复也照样交过去。 */
        PRESS_NOW,

        /** 松开了，没到长按：执行按一下的操作，只执行一次。 */
        PRESS,

        /** 按住到了长按：执行长按的操作，只执行一次。 */
        LONG_PRESS,

        /** 在等松开或长按，或者长按已经执行过：收下这个事件，什么都不做。 */
        CONSUME,

        /** 不是在等的键。 */
        IGNORE,
    }

    private var pending: Int? = null
    private var longPressed = false

    /** [keyCode] 正在等松开（按下后还没松开）。 */
    fun isPending(keyCode: Int): Boolean = pending == keyCode

    fun onDown(keyCode: Int, repeatCount: Int, hasLongPress: Boolean): Outcome = when {
        !hasLongPress -> {
            if (repeatCount == 0) pending = null
            Outcome.PRESS_NOW
        }
        repeatCount == 0 -> {
            pending = keyCode
            longPressed = false
            Outcome.CONSUME
        }
        pending == keyCode && !longPressed -> {
            longPressed = true
            Outcome.LONG_PRESS
        }
        // 按下时控制栏还开着（没记下），收起后才收到重复：不当作长按
        else -> Outcome.CONSUME
    }

    fun onUp(keyCode: Int): Outcome {
        if (pending != keyCode) return Outcome.IGNORE
        pending = null
        return if (longPressed) Outcome.CONSUME else Outcome.PRESS
    }

    /** 这次按下改做别的了（比如按确认键跳过片头），松开时不再执行。 */
    fun cancel() {
        pending = null
    }
}
