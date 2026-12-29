package io.github.gladtbam.koi.core.data

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.gladtbam.koi.core.model.TitleDisplay
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** 片名显示译名还是原名，各账号共用。 */
interface TitleDisplaySetting {
    val display: StateFlow<TitleDisplay>

    fun set(display: TitleDisplay)
}

/** 同步读：第一次显示首页时就要知道，不然会先闪一下译名。 */
@Singleton
internal class PreferencesTitleDisplaySetting @Inject constructor(@ApplicationContext context: Context) :
    TitleDisplaySetting {

    private val prefs = context.getSharedPreferences("koi_appearance", Context.MODE_PRIVATE)

    override val display = MutableStateFlow(
        prefs.getString(KEY, null)?.let { stored ->
            TitleDisplay.entries.firstOrNull { it.name == stored }
        } ?: TitleDisplay.TRANSLATED,
    )

    override fun set(display: TitleDisplay) {
        prefs.edit { putString(KEY, display.name) }
        this.display.value = display
    }

    private companion object {
        const val KEY = "title_display"
    }
}
