package io.github.gladtbam.koi.core.data

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.view.ContextThemeWrapper
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.gladtbam.koi.core.model.UiScale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** 界面大小，各账号共用。改了以后要重建 Activity 才生效，见 [ActivityOverrides]。 */
interface UiScaleSetting {
    val scale: StateFlow<UiScale>

    fun set(scale: UiScale)
}

@Singleton
internal class PreferencesUiScaleSetting @Inject constructor(@ApplicationContext context: Context) : UiScaleSetting {

    private val prefs = prefs(context)

    override val scale = MutableStateFlow(read(prefs))

    override fun set(scale: UiScale) {
        prefs.edit { putString(KEY, scale.name) }
        this.scale.value = scale
    }

    internal companion object {
        private const val KEY = "ui_scale"

        private fun prefs(context: Context) = context.getSharedPreferences("koi_appearance", Context.MODE_PRIVATE)

        private fun read(prefs: SharedPreferences): UiScale =
            prefs.getString(KEY, null)?.let { stored -> UiScale.entries.firstOrNull { it.name == stored } }
                ?: UiScale.STANDARD

        /** Activity 创建时就要知道，这时还没有注入。 */
        fun saved(context: Context): UiScale = read(prefs(context))
    }
}

/** 按 [scale] 把屏幕密度 [base] 调大或调小：密度越大，同样的 dp 占的像素越多。 */
internal fun scaledDensity(base: Int, scale: UiScale): Int = (base * scale.percent / 100f).roundToInt()

/** 设置里选的界面语言和界面大小，在创建页面之前换到 Activity 的配置里，弹窗和面板也跟着变。 */
object ActivityOverrides {

    /** 在 Activity 的 attachBaseContext 里、super 之后调用，只能调用一次。跟随系统的几项不覆盖。 */
    fun applyTo(activity: ContextThemeWrapper, base: Context) {
        val overrides = Configuration()
        val scale = PreferencesUiScaleSetting.saved(base)
        if (scale != UiScale.STANDARD) {
            overrides.densityDpi = scaledDensity(
                base.resources.configuration.densityDpi,
                scale,
            )
        }
        AppLanguageSetting.overrideLocales(base, overrides)
        if (overrides != Configuration()) activity.applyOverrideConfiguration(overrides)
    }
}
