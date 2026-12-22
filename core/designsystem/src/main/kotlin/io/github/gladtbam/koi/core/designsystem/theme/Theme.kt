package io.github.gladtbam.koi.core.designsystem.theme

import android.app.Activity
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit
import androidx.core.graphics.drawable.toDrawable
import androidx.tv.material3.ColorScheme
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme

/** 设置里可选的几套主题，都是深色的。[storedValue] 是存下来的名字，导出的设置文件里也用它，不能改。 */
enum class KoiThemeStyle(val storedValue: String, internal val palette: ThemePalette) {
    BLUE("blue", BluePalette),
    KOI_RED("koi-red", KoiRedPalette),
    MATCHA("matcha", MatchaPalette),
    LAVENDER("lavender", LavenderPalette),

    /** 纯黑背景，适合 OLED 电视。 */
    BLACK("black", BlackPalette),
    ;

    internal companion object {
        /** 没存过或者认不出的值都用默认的蓝色。 */
        fun fromStored(value: String?): KoiThemeStyle = entries.firstOrNull { it.storedValue == value } ?: BLUE
    }
}

internal fun colorScheme(palette: ThemePalette): ColorScheme = darkColorScheme(
    primary = palette.primary,
    onPrimary = palette.onPrimary,
    background = palette.background,
    onBackground = KoiPalette.TextPrimary,
    surface = palette.surface,
    onSurface = KoiPalette.TextPrimary,
    surfaceVariant = palette.panel,
    onSurfaceVariant = KoiPalette.TextSecondary,
    // 按钮、列表项获得焦点时整体反色：浅色底配深色字
    inverseSurface = KoiPalette.TextPrimary,
    inverseOnSurface = palette.background,
    error = KoiPalette.Error,
    onError = palette.background,
    border = palette.border,
    borderVariant = palette.panel,
)

/**
 * [style] 不填是默认的蓝色，预览用；应用里的页面用 [savedKoiThemeStyle]。
 *
 * 换主题时重新建一层 MaterialTheme：TV Material 把开关、单选圈的默认颜色缓存在第一次的配色上，
 * 只换配色的话它们还是旧的颜色。页面内容用 movableContentOf 挪到新的一层里，返回栈、滚动位置和焦点都保留。
 */
@Composable
fun KoiTheme(style: KoiThemeStyle = KoiThemeStyle.BLUE, content: @Composable () -> Unit) {
    val colorScheme = remember(style) { colorScheme(style.palette) }
    val colors = remember(style) { koiColors(style.palette) }
    val currentContent by rememberUpdatedState(content)
    val movableContent = remember { movableContentOf { currentContent() } }
    CompositionLocalProvider(LocalKoiColors provides colors) {
        key(style) {
            MaterialTheme(
                colorScheme = colorScheme,
                typography = KoiTypography,
                content = movableContent,
            )
        }
    }
}

/** 设置里选的主题；在设置里换了，正在显示的页面马上跟着换。 */
@Composable
fun savedKoiThemeStyle(): KoiThemeStyle = KoiThemeSetting.get(LocalContext.current)

/**
 * 设置里选的主题。
 *
 * 存在 SharedPreferences 里，不放进 DataStore：页面创建时就要同步读到，不然会先用默认的颜色画一帧。
 * 读到的值放在 Compose 的状态里，几个页面（主界面、播放页、屏保）读的是同一份，改了都跟着换，不用重建。
 */
object KoiThemeSetting {

    private const val PREFS = "koi_theme"
    private const val KEY = "style"

    @Volatile
    private var state: MutableState<KoiThemeStyle>? = null

    fun get(context: Context): KoiThemeStyle = state(context).value

    /** 页面画出来之前的窗口背景也换成这套主题的，启动时不闪一下别的颜色。在 onCreate 里调用。 */
    fun applyWindowBackground(activity: Activity) {
        activity.window.setBackgroundDrawable(get(activity).palette.background.toArgb().toDrawable())
    }

    fun set(context: Context, style: KoiThemeStyle) {
        if (get(context) == style) return
        prefs(context).edit { putString(KEY, style.storedValue) }
        state(context).value = style
    }

    private fun state(context: Context): MutableState<KoiThemeStyle> = state ?: synchronized(this) {
        state ?: mutableStateOf(KoiThemeStyle.fromStored(prefs(context).getString(KEY, null))).also { state = it }
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/** 访问业务语义颜色：`KoiTheme.colors.playerScrim`。 */
object KoiTheme {
    val colors: KoiColors
        @Composable
        @ReadOnlyComposable
        get() = LocalKoiColors.current
}
