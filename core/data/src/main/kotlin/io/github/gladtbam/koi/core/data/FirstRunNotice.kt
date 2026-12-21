package io.github.gladtbam.koi.core.data

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 第一次打开时的说明页看过没有。
 *
 * 说明页不要求同意，只是告诉用户 Koi 存什么、连哪里，以及隐私政策和使用条款在哪里看。
 * 记的是看过的版本：说明的内容有重要变化时把 [CURRENT_VERSION] 加一，用户会再看到一次。
 */
@Singleton
class FirstRunNotice @Inject constructor(@ApplicationContext context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _acknowledged = MutableStateFlow(prefs.getInt(KEY_VERSION, 0) >= CURRENT_VERSION)

    val acknowledged: StateFlow<Boolean> = _acknowledged.asStateFlow()

    fun acknowledge() {
        prefs.edit { putInt(KEY_VERSION, CURRENT_VERSION) }
        _acknowledged.value = true
    }

    private companion object {
        const val PREFS = "koi_first_run"
        const val KEY_VERSION = "notice_version"
        const val CURRENT_VERSION = 2
    }
}
