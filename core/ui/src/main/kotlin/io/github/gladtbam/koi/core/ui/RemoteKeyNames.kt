package io.github.gladtbam.koi.core.ui

import android.view.KeyEvent
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.gladtbam.koi.core.model.RemoteAction
import io.github.gladtbam.koi.core.model.SeekSeconds

/** 遥控器上一个键的名字；几个键（十个数字键）一起时是它们的统称。 */
@Composable
fun remoteKeyName(keys: List<Int>): String =
    if (keys.size > 1) stringResource(R.string.ui_remote_key_digits) else keyName(keys.first())

@Composable
private fun keyName(keyCode: Int): String {
    if (keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9) {
        return stringResource(R.string.ui_remote_key_digit, keyCode - KeyEvent.KEYCODE_0)
    }
    val res = when (keyCode) {
        KeyEvent.KEYCODE_DPAD_CENTER -> R.string.ui_remote_key_ok
        KeyEvent.KEYCODE_DPAD_UP -> R.string.ui_remote_key_up
        KeyEvent.KEYCODE_DPAD_DOWN -> R.string.ui_remote_key_down
        KeyEvent.KEYCODE_DPAD_LEFT -> R.string.ui_remote_key_left
        KeyEvent.KEYCODE_DPAD_RIGHT -> R.string.ui_remote_key_right
        KeyEvent.KEYCODE_CHANNEL_UP -> R.string.ui_remote_key_channel_up
        KeyEvent.KEYCODE_CHANNEL_DOWN -> R.string.ui_remote_key_channel_down
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> R.string.ui_remote_key_play_pause
        KeyEvent.KEYCODE_MEDIA_PLAY -> R.string.ui_remote_key_play
        KeyEvent.KEYCODE_MEDIA_PAUSE -> R.string.ui_remote_key_pause
        KeyEvent.KEYCODE_MEDIA_REWIND -> R.string.ui_remote_key_rewind
        KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> R.string.ui_remote_key_fast_forward
        KeyEvent.KEYCODE_MEDIA_PREVIOUS -> R.string.ui_remote_key_previous
        KeyEvent.KEYCODE_MEDIA_NEXT -> R.string.ui_remote_key_next
        KeyEvent.KEYCODE_MEDIA_STOP -> R.string.ui_remote_key_stop
        KeyEvent.KEYCODE_INFO -> R.string.ui_remote_key_info
        KeyEvent.KEYCODE_MENU -> R.string.ui_remote_key_menu
        KeyEvent.KEYCODE_PROG_RED -> R.string.ui_remote_key_red
        KeyEvent.KEYCODE_PROG_GREEN -> R.string.ui_remote_key_green
        KeyEvent.KEYCODE_PROG_YELLOW -> R.string.ui_remote_key_yellow
        KeyEvent.KEYCODE_PROG_BLUE -> R.string.ui_remote_key_blue
        KeyEvent.KEYCODE_CAPTIONS -> R.string.ui_remote_key_captions
        KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK -> R.string.ui_remote_key_audio_track
        KeyEvent.KEYCODE_GUIDE -> R.string.ui_remote_key_guide
        KeyEvent.KEYCODE_SETTINGS -> R.string.ui_remote_key_settings
        KeyEvent.KEYCODE_BOOKMARK -> R.string.ui_remote_key_bookmark
        KeyEvent.KEYCODE_LAST_CHANNEL -> R.string.ui_remote_key_last_channel
        KeyEvent.KEYCODE_MEDIA_RECORD -> R.string.ui_remote_key_record
        else -> null
    }
    return if (res != null) {
        stringResource(res)
    } else {
        stringResource(R.string.ui_remote_key_other, KeyEvent.keyCodeToString(keyCode).removePrefix("KEYCODE_"))
    }
}

@StringRes
private fun actionLabel(action: RemoteAction): Int = when (action) {
    RemoteAction.PLAY_PAUSE -> R.string.ui_remote_action_play_pause
    RemoteAction.PLAY -> R.string.ui_remote_action_play
    RemoteAction.PAUSE -> R.string.ui_remote_action_pause
    RemoteAction.SCRUB_BACK -> R.string.ui_remote_action_scrub_back
    RemoteAction.SCRUB_FORWARD -> R.string.ui_remote_action_scrub_forward
    RemoteAction.SEEK_BACK -> R.string.ui_remote_action_seek_back
    RemoteAction.SEEK_FORWARD -> R.string.ui_remote_action_seek_forward
    RemoteAction.PREVIOUS_CHAPTER -> R.string.ui_remote_action_previous_chapter
    RemoteAction.NEXT_CHAPTER -> R.string.ui_remote_action_next_chapter
    RemoteAction.CHAPTER_OR_BIG_STEP_BACK -> R.string.ui_remote_action_chapter_or_big_step_back
    RemoteAction.CHAPTER_OR_BIG_STEP_FORWARD -> R.string.ui_remote_action_chapter_or_big_step_forward
    RemoteAction.JUMP_BY_DIGIT -> R.string.ui_remote_action_jump_by_digit
    RemoteAction.JUMP_TO_TIME -> R.string.ui_remote_action_jump_to_time
    RemoteAction.JUMP_BACK -> R.string.ui_remote_action_jump_back
    RemoteAction.FRAME_BACK -> R.string.ui_remote_action_frame_back
    RemoteAction.FRAME_FORWARD -> R.string.ui_remote_action_frame_forward
    RemoteAction.PREVIOUS_EPISODE -> R.string.ui_remote_action_previous_episode
    RemoteAction.NEXT_EPISODE -> R.string.ui_remote_action_next_episode
    RemoteAction.SHOW_CONTROLS -> R.string.ui_remote_action_show_controls
    RemoteAction.SUBTITLE_PANEL -> R.string.ui_remote_action_subtitle_panel
    RemoteAction.AUDIO_PANEL -> R.string.ui_remote_action_audio_panel
    RemoteAction.QUALITY_PANEL -> R.string.ui_remote_action_quality_panel
    RemoteAction.SPEED_PANEL -> R.string.ui_remote_action_speed_panel
    RemoteAction.PICTURE_SIZE_PANEL -> R.string.ui_remote_action_picture_panel
    RemoteAction.SLEEP_TIMER_PANEL -> R.string.ui_remote_action_sleep_timer_panel
    RemoteAction.FAST_WHILE_HELD -> R.string.ui_remote_action_fast_while_held
    RemoteAction.TOGGLE_NIGHT_MODE -> R.string.ui_remote_action_toggle_night_mode
    RemoteAction.CHAPTER_PANEL -> R.string.ui_remote_action_chapter_panel
    RemoteAction.PLAYBACK_INFO -> R.string.ui_remote_action_playback_info
    RemoteAction.NEXT_SUBTITLE -> R.string.ui_remote_action_next_subtitle
    RemoteAction.TOGGLE_SUBTITLES -> R.string.ui_remote_action_toggle_subtitles
    RemoteAction.NEXT_AUDIO -> R.string.ui_remote_action_next_audio
    RemoteAction.SUBTITLE_EARLIER -> R.string.ui_remote_action_subtitle_earlier
    RemoteAction.SUBTITLE_LATER -> R.string.ui_remote_action_subtitle_later
    RemoteAction.PREVIOUS_SUBTITLE_LINE -> R.string.ui_remote_action_previous_subtitle_line
    RemoteAction.NEXT_SUBTITLE_LINE -> R.string.ui_remote_action_next_subtitle_line
    RemoteAction.TOGGLE_FAVORITE -> R.string.ui_remote_action_toggle_favorite
    RemoteAction.SCREENSHOT -> R.string.ui_remote_action_screenshot
    RemoteAction.SCREENSHOT_WITHOUT_SUBTITLES -> R.string.ui_remote_action_screenshot_without_subtitles
    RemoteAction.CHILD_LOCK -> R.string.ui_remote_action_child_lock
    RemoteAction.EXIT -> R.string.ui_remote_action_exit
    RemoteAction.NONE -> R.string.ui_remote_action_none
}

/** 操作的名字，后退、前进写上设置里选的秒数。 */
@Composable
fun remoteActionText(action: RemoteAction, seekSeconds: SeekSeconds): String = when (action) {
    RemoteAction.SEEK_BACK -> stringResource(R.string.ui_remote_action_seek_back, seekSeconds.back.toString())
    RemoteAction.SEEK_FORWARD -> stringResource(R.string.ui_remote_action_seek_forward, seekSeconds.forward.toString())
    else -> stringResource(actionLabel(action))
}

/** 操作名字下面的一行说明；不用说明的为 null。 */
@StringRes
fun remoteActionDetail(action: RemoteAction): Int? = when (action) {
    RemoteAction.CHAPTER_OR_BIG_STEP_BACK,
    RemoteAction.CHAPTER_OR_BIG_STEP_FORWARD,
    -> R.string.ui_remote_action_big_step_detail
    RemoteAction.FRAME_BACK, RemoteAction.FRAME_FORWARD -> R.string.ui_remote_action_frame_detail
    RemoteAction.PREVIOUS_SUBTITLE_LINE -> R.string.ui_remote_action_previous_subtitle_line_detail
    RemoteAction.TOGGLE_SUBTITLES -> R.string.ui_remote_action_toggle_subtitles_detail
    RemoteAction.TOGGLE_FAVORITE -> R.string.ui_remote_action_toggle_favorite_detail
    RemoteAction.CHILD_LOCK -> R.string.ui_remote_action_child_lock_detail
    else -> null
}
