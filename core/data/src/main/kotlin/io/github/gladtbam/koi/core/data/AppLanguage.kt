package io.github.gladtbam.koi.core.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.LocaleList
import android.view.ContextThemeWrapper
import androidx.core.content.edit

/** 界面语言：跟随系统（系统是中文时显示简体中文，其他语言显示英文），或者固定一种。 */
enum class AppLanguage(internal val storedValue: String, val languageTag: String?) {
    SYSTEM("system", null),
    ENGLISH("en", "en"),
    SIMPLIFIED_CHINESE("zh-CN", "zh-CN"),
    ;

    companion object {
        /** 没存过或者认不出的值都当作跟随系统。 */
        fun fromStored(value: String?): AppLanguage = entries.firstOrNull { it.storedValue == value } ?: SYSTEM
    }
}

/**
 * 设置里选的界面语言。
 *
 * 存在 SharedPreferences 里，不放进 DataStore：Activity 创建时（attachBaseContext）就要同步读到，
 * 这时还不能等协程。改了以后要重建 Activity 才生效。
 */
object AppLanguageSetting {

    private const val PREFS = "koi_app_language"
    private const val KEY = "language"

    /** 这个进程里是否改过默认语言，改回跟随系统时要恢复。 */
    @Volatile
    private var overridden = false

    fun get(context: Context): AppLanguage =
        AppLanguage.fromStored(prefs(context).getString(KEY, null))

    /**
     * 存下新的选择，返回是否真的变了。内存里的值马上更新，接着重建 Activity 就能读到；
     * 写文件在后台，离开页面前系统会等它写完。
     */
    fun set(context: Context, language: AppLanguage): Boolean {
        if (get(context) == language) return false
        prefs(context).edit { putString(KEY, language.storedValue) }
        return true
    }

    /**
     * 在 Activity 的 attachBaseContext 里、super 之后调用。
     *
     * 选了固定语言时只覆盖这个 Activity 配置里的语言，其他配置照系统的，屏幕配置变化时也保留；
     * 同时改进程的默认语言，跟随默认语言的日期格式、缺语言时的字形也一致。跟随系统时什么都不覆盖。
     *
     * Koi 发布的是包含全部语言的 APK，不是按语言拆分下载的 App Bundle，不需要先下载语言资源。
     */
    @SuppressLint("AppBundleLocaleChanges")
    fun applyTo(activity: ContextThemeWrapper, base: Context) {
        val locales = get(base).languageTag?.let(LocaleList::forLanguageTags)
        if (locales != null) {
            activity.applyOverrideConfiguration(Configuration().apply { setLocales(locales) })
            LocaleList.setDefault(locales)
            overridden = true
        } else if (overridden) {
            // 同一个进程里刚从固定语言改回跟随系统
            LocaleList.setDefault(Resources.getSystem().configuration.locales)
            overridden = false
        }
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
