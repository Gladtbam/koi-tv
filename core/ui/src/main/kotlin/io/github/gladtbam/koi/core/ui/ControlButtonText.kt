package io.github.gladtbam.koi.core.ui

import io.github.gladtbam.koi.core.model.ControlButton

/** 控制栏上按钮的名字，设置里也用。 */
fun controlButtonText(button: ControlButton): Int = when (button) {
    ControlButton.SUBTITLES -> R.string.ui_control_subtitles
    ControlButton.AUDIO -> R.string.ui_control_audio
    ControlButton.QUALITY -> R.string.ui_control_quality
    ControlButton.PICTURE -> R.string.ui_control_picture
    ControlButton.SPEED -> R.string.ui_control_speed
    ControlButton.SLEEP_TIMER -> R.string.ui_control_sleep_timer
    ControlButton.JUMP_TO_TIME -> R.string.ui_control_jump_to_time
    ControlButton.CHAPTERS -> R.string.ui_control_chapters
    ControlButton.INFO -> R.string.ui_control_info
}
