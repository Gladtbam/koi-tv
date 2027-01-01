package io.github.gladtbam.koi.core.model

/**
 * 播放页里遥控器按键能做的操作。名字存进设置文件，改名会让旧设置失效。
 */
enum class RemoteAction {
    PLAY_PAUSE,
    PLAY,
    PAUSE,

    /** 快退、快进：按住加速，松开一会儿后跳过去。 */
    SCRUB_BACK,
    SCRUB_FORWARD,

    /** 直接后退、前进，和控制栏上的按钮一样，秒数见 [SeekSeconds]。 */
    SEEK_BACK,
    SEEK_FORWARD,
    PREVIOUS_CHAPTER,
    NEXT_CHAPTER,

    /** 上一章、下一章；没有章节（或者已经是最后一章）时后退、前进一大步，见 Kodi 的 ChapterOrBigStep。 */
    CHAPTER_OR_BIG_STEP_BACK,
    CHAPTER_OR_BIG_STEP_FORWARD,

    /** 数字键跳到片长的几成：1 是 10%，0 回到开头。只有数字键能选。 */
    JUMP_BY_DIGIT,

    /** 打开输入时间的面板；数字键绑定它时，按下的数字就是输入的第一位。 */
    JUMP_TO_TIME,

    /** 跳得很远之后回到跳之前的位置，再按一次又回来。 */
    JUMP_BACK,

    /** 暂停后退回上一帧、走到下一帧，按住连续走。 */
    FRAME_BACK,
    FRAME_FORWARD,
    PREVIOUS_EPISODE,
    NEXT_EPISODE,
    SHOW_CONTROLS,
    SUBTITLE_PANEL,
    AUDIO_PANEL,
    QUALITY_PANEL,
    SPEED_PANEL,
    PICTURE_SIZE_PANEL,
    SLEEP_TIMER_PANEL,
    CHAPTER_PANEL,
    PLAYBACK_INFO,

    /** 换到下一条字幕，最后一条之后是关闭字幕。 */
    NEXT_SUBTITLE,

    /** 关掉字幕；已经关着时恢复刚才关掉的，第二条也一起。 */
    TOGGLE_SUBTITLES,

    /** 换到下一条能播放的音轨。 */
    NEXT_AUDIO,
    SUBTITLE_EARLIER,
    SUBTITLE_LATER,

    /** 跳到上一句字幕开始的地方重听；这句已经说了一会儿时回到这句的开头。 */
    PREVIOUS_SUBTITLE_LINE,

    /** 跳到下一句字幕。 */
    NEXT_SUBTITLE_LINE,

    /** 按住时加速播放，松开恢复原来的速度。 */
    FAST_WHILE_HELD,

    /** 打开或关掉夜间模式。 */
    TOGGLE_NIGHT_MODE,

    /** 收藏或取消收藏正在放的；单集算整部剧。 */
    TOGGLE_FAVORITE,

    /** 把现在的画面存成图片，在手机上查看。带不带字幕照“更多”里的设置。 */
    SCREENSHOT,

    /** 同上，不带字幕，不管“更多”里怎么设的。 */
    SCREENSHOT_WITHOUT_SUBTITLES,

    /** 开童锁：之后遥控器的按键都不起作用，直到依次按上、上、下、下、确认。 */
    CHILD_LOCK,
    EXIT,

    /** 不做任何事，按键交给系统。 */
    NONE,
}

/** 按键说明里的一行：一个键（或者操作都相同的十个数字键），按一下和长按各做什么，没有时为 null。 */
data class RemoteKeyHelp(val keys: List<Int>, val press: RemoteAction?, val longPress: RemoteAction?)
