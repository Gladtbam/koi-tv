package io.github.gladtbam.koi.core.data

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.gladtbam.koi.core.model.PosterSize
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** 媒体库里海报的大小。看电视的距离对谁都一样，所以各账号共用。 */
interface PosterSizeSetting {
    val size: StateFlow<PosterSize>

    fun set(size: PosterSize)
}

/** 同步读：第一次显示网格时就要知道大小，不然会先按默认的排一遍。 */
@Singleton
internal class PreferencesPosterSizeSetting @Inject constructor(@ApplicationContext context: Context) :
    PosterSizeSetting {

    private val prefs = context.getSharedPreferences("koi_appearance", Context.MODE_PRIVATE)

    override val size = MutableStateFlow(
        prefs.getString(KEY, null)?.let { stored -> PosterSize.entries.firstOrNull { it.name == stored } }
            ?: PosterSize.MEDIUM,
    )

    override fun set(size: PosterSize) {
        prefs.edit { putString(KEY, size.name) }
        this.size.value = size
    }

    private companion object {
        const val KEY = "poster_size"
    }
}
