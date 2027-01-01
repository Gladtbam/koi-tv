package io.github.gladtbam.koi.core.model

import kotlinx.serialization.Serializable

/** 控制栏右边能自己排的按钮，默认都按这个顺序放在控制栏上。最后还有“更多”，收起来的都在它里面，所以它不能收起。 */
enum class ControlButton { SUBTITLES, AUDIO, QUALITY, PICTURE, SPEED, SLEEP_TIMER, JUMP_TO_TIME, CHAPTERS, INFO }

/** 控制栏右边的按钮排什么顺序，哪些收进“更多”。存的是名字：另一台电视的版本新一些时，这里不认识的按钮跳过。 */
@Serializable
data class ControlBarLayout(val order: List<String> = emptyList(), val tucked: Set<String> = emptySet()) {

    /** 全部按钮，按排好的顺序。 */
    val buttons: List<ControlButton> get() = SavedOrder.arrange(order, NAMES).map(ControlButton::valueOf)

    fun isOnBar(button: ControlButton): Boolean = button.name !in tucked

    fun withOnBar(button: ControlButton, onBar: Boolean): ControlBarLayout =
        copy(tucked = if (onBar) tucked - button.name else tucked + button.name)

    fun withMoved(button: ControlButton, target: Int): ControlBarLayout =
        copy(order = SavedOrder.move(order, NAMES, button.name, target))

    private companion object {
        val NAMES = ControlButton.entries.map { it.name }
    }
}
