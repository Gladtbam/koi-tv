package io.github.gladtbam.koi.core.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.LocaleList
import androidx.core.content.edit

/** 界面语言：跟随系统（系统是中文时按地区显示简体或繁体中文，其他语言显示英文），或者固定一种。 */
enum class AppLanguage(internal val storedValue: String, val languageTag: String?) {
    SYSTEM("system", null),
    ENGLISH("en", "en"),
    SIMPLIFIED_CHINESE("zh-CN", "zh-CN"),
    TRADITIONAL_CHINESE("zh-TW", "zh-TW"),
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

    fun get(context: Context): AppLanguage = AppLanguage.fromStored(prefs(context).getString(KEY, null))

    /** 现在的界面语言（BCP 47）。跟随系统时是电视的语言，Koi 没有翻译成这种语言时也是。 */
    internal fun languageTag(context: Context): String =
        get(context).languageTag ?: Resources.getSystem().configuration.locales[0].toLanguageTag()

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
     * Activity 创建时把选的语言写进要覆盖的配置 [overrides]，见 [ActivityOverrides]。
     *
     * 选了固定语言时只覆盖这个 Activity 配置里的语言，其他配置照系统的，屏幕配置变化时也保留；
     * 同时改进程的默认语言，跟随默认语言的日期格式、缺语言时的字形也一致。跟随系统时什么都不覆盖。
     *
     * Koi 发布的是包含全部语言的 APK，不是按语言拆分下载的 App Bundle，不需要先下载语言资源。
     */
    @SuppressLint("AppBundleLocaleChanges")
    internal fun overrideLocales(base: Context, overrides: Configuration) {
        val locales = get(base).languageTag?.let(LocaleList::forLanguageTags)
        if (locales != null) {
            overrides.setLocales(locales)
            LocaleList.setDefault(locales)
            overridden = true
        } else if (overridden) {
            // 同一个进程里刚从固定语言改回跟随系统
            LocaleList.setDefault(Resources.getSystem().configuration.locales)
            overridden = false
        }
    }

    /**
     * 不是 Activity 的界面（系统屏保）用的 Context：选了固定语言时换成这种语言，跟随系统时原样返回。
     * 不改进程的默认语言，免得影响同一进程里正在显示的页面。和 [overrideLocales] 一样，APK 里有全部语言，不用先下载。
     */
    @SuppressLint("AppBundleLocaleChanges")
    fun localized(context: Context): Context {
        val locales = get(context).languageTag?.let(LocaleList::forLanguageTags) ?: return context
        val configuration = Configuration(context.resources.configuration).apply { setLocales(locales) }
        return context.createConfigurationContext(configuration)
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
