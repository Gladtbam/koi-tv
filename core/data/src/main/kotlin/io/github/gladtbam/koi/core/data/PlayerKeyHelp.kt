package io.github.gladtbam.koi.core.data

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** 第一次播放时的按键说明看过没有。只记在这台电视上，导出设置时不带。 */
@Singleton
class PlayerKeyHelp @Inject constructor(@ApplicationContext context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    var seen: Boolean
        get() = prefs.getBoolean(KEY_SEEN, false)
        set(value) = prefs.edit { putBoolean(KEY_SEEN, value) }

    private companion object {
        const val PREFS = "koi_key_help"
        const val KEY_SEEN = "seen"
    }
}
