package io.github.gladtbam.koi.core.designsystem.theme

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit
import androidx.core.graphics.drawable.toDrawable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.time.LocalTime
import kotlinx.coroutines.delay

/** 深色和浅色主题怎么换。[storedValue] 是存下来的名字，不能改。 */
enum class KoiThemeMode(val storedValue: String) {
    /** 一直用同一套。 */
    FIXED("fixed"),

    /** 白天用浅色的，其余时间用深色的。 */
    BY_TIME("time"),

    /** 跟着系统的深色模式。很多电视的系统没有这个开关，一直是同一种。 */
    SYSTEM("system"),
}

/**
 * 设置里选的主题。[fixed] 是一直用同一套时的那一套；会换的时候，浅色用 [light]，深色用 [dark]。
 * [lightChoice] 和 [darkChoice] 是单独选过的，没选过时是 null，按 [fixed] 的色调来。
 * 白天从 [dayStartHour] 点到 [dayEndHour] 点。
 */
@Immutable
data class KoiThemeSettings(
    val mode: KoiThemeMode = KoiThemeMode.FIXED,
    val fixed: KoiThemeStyle = KoiThemeStyle.BLUE,
    val lightChoice: KoiThemeStyle? = null,
    val darkChoice: KoiThemeStyle? = null,
    val dayStartHour: Int = DEFAULT_DAY_START,
    val dayEndHour: Int = DEFAULT_DAY_END,
) {
    val light: KoiThemeStyle get() = lightChoice ?: if (fixed.isLight) fixed else fixed.counterpart

    val dark: KoiThemeStyle get() = darkChoice ?: if (fixed.isLight) fixed.counterpart else fixed

    /** 现在用哪一套：[hour] 是几点，[systemDark] 是系统开着深色模式。 */
    fun style(hour: Int, systemDark: Boolean): KoiThemeStyle = when (mode) {
        KoiThemeMode.FIXED -> fixed
        KoiThemeMode.BY_TIME -> if (hour in dayStartHour until dayEndHour) light else dark
        KoiThemeMode.SYSTEM -> if (systemDark) dark else light
    }

    /** 叠在视频上的页面和屏保用的，总是深色：浅色的面板在画面上刺眼。 */
    val playerStyle: KoiThemeStyle get() = if (mode == KoiThemeMode.FIXED && !fixed.isLight) fixed else dark

    /** 不合适的几项（别的版本写的、改坏了的）换回 [fallback] 的。 */
    internal fun coerced(fallback: KoiThemeSettings): KoiThemeSettings = copy(
        lightChoice = if (lightChoice?.isLight != false) lightChoice else fallback.lightChoice,
        darkChoice = if (darkChoice?.isLight != true) darkChoice else fallback.darkChoice,
        dayStartHour = if (dayStartHour in HOURS) dayStartHour else fallback.dayStartHour,
        dayEndHour = if (dayEndHour in HOURS) dayEndHour else fallback.dayEndHour,
    )

    companion object {
        const val DEFAULT_DAY_START = 7
        const val DEFAULT_DAY_END = 19

        /** 设置里白天可以从几点开始、到几点结束。两段不重叠，结束总在开始之后。 */
        val DAY_STARTS = 4..11
        val DAY_ENDS = 15..23

        private val HOURS = 1..23
    }
}

/** 浏览页用的主题；在设置里换了、到了切换的时间，正在显示的页面马上跟着换。 */
@Composable
fun savedKoiThemeStyle(): KoiThemeStyle {
    val settings = KoiThemeSetting.get(LocalContext.current)
    val hour = if (settings.mode == KoiThemeMode.BY_TIME) rememberHour() else 0
    return settings.style(hour, isSystemInDarkTheme())
}

/** 播放页、投屏和屏保用的主题，见 [KoiThemeSettings.playerStyle]。 */
@Composable
fun savedPlayerThemeStyle(): KoiThemeStyle = KoiThemeSetting.get(LocalContext.current).playerStyle

/** 现在几点。只在页面显示着时更新，回到页面时先更新一次；每分钟看一次，电视对时、换时区后也跟得上。 */
@Composable
private fun rememberHour(): Int {
    var hour by remember { mutableIntStateOf(LocalTime.now().hour) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                hour = LocalTime.now().hour
                delay(MINUTE_MS - System.currentTimeMillis() % MINUTE_MS)
            }
        }
    }
    return hour
}

private const val MINUTE_MS = 60_000L

/**
 * 存下来的 [KoiThemeSettings]。
 *
 * 存在 SharedPreferences 里，不放进 DataStore：页面创建时就要同步读到，不然会先用默认的颜色画一帧。
 * 读到的值放在 Compose 的状态里，几个页面（主界面、播放页、屏保）读的是同一份，改了都跟着换，不用重建。
 */
object KoiThemeSetting {

    private const val PREFS = "koi_theme"

    /** 一直用同一套时的主题。以前只有这一项，名字不能改。 */
    private const val KEY_FIXED = "style"
    private const val KEY_MODE = "mode"
    private const val KEY_LIGHT = "light"
    private const val KEY_DARK = "dark"
    private const val KEY_DAY_START = "day_start"
    private const val KEY_DAY_END = "day_end"

    @Volatile
    private var state: MutableState<KoiThemeSettings>? = null

    fun get(context: Context): KoiThemeSettings = state(context).value

    /** 页面画出来之前的窗口背景也换成这套主题的，不闪一下别的颜色。在 onCreate 里调用。 */
    fun applyWindowBackground(activity: Activity) {
        val systemDark =
            activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES
        applyWindowBackground(activity, get(activity).style(LocalTime.now().hour, systemDark))
    }

    /** 同上，给叠在视频上的页面和屏保用。 */
    fun applyPlayerWindowBackground(activity: Activity) = applyWindowBackground(activity, get(activity).playerStyle)

    /** 正在显示时换了主题也要换：两个页面淡入淡出时，窗口背景会透出来。 */
    fun applyWindowBackground(activity: Activity, style: KoiThemeStyle) {
        activity.window.setBackgroundDrawable(style.palette.background.toArgb().toDrawable())
    }

    fun update(context: Context, transform: (KoiThemeSettings) -> KoiThemeSettings) {
        val current = get(context)
        val updated = transform(current).coerced(current)
        if (updated == current) return
        prefs(context).edit {
            putString(KEY_FIXED, updated.fixed.storedValue)
            putString(KEY_MODE, updated.mode.storedValue)
            // null 时删掉这一项
            putString(KEY_LIGHT, updated.lightChoice?.storedValue)
            putString(KEY_DARK, updated.darkChoice?.storedValue)
            putInt(KEY_DAY_START, updated.dayStartHour)
            putInt(KEY_DAY_END, updated.dayEndHour)
        }
        state(context).value = updated
    }

    private fun state(context: Context): MutableState<KoiThemeSettings> = state ?: synchronized(this) {
        state ?: mutableStateOf(read(context)).also { state = it }
    }

    private fun read(context: Context): KoiThemeSettings {
        val prefs = prefs(context)
        fun style(key: String) =
            prefs.getString(key, null)?.let { stored -> KoiThemeStyle.entries.firstOrNull { it.storedValue == stored } }
        val defaults = KoiThemeSettings(fixed = KoiThemeStyle.fromStored(prefs.getString(KEY_FIXED, null)))
        return defaults.copy(
            mode = KoiThemeMode.entries.firstOrNull { it.storedValue == prefs.getString(KEY_MODE, null) }
                ?: defaults.mode,
            lightChoice = style(KEY_LIGHT),
            darkChoice = style(KEY_DARK),
            dayStartHour = prefs.getInt(KEY_DAY_START, defaults.dayStartHour),
            dayEndHour = prefs.getInt(KEY_DAY_END, defaults.dayEndHour),
        ).coerced(defaults)
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
