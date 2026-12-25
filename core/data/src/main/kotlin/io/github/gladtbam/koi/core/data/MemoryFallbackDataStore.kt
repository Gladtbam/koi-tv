package io.github.gladtbam.koi.core.data

import android.util.Log
import androidx.datastore.core.DataStore
import java.io.IOException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 电视的存储空间满了时，DataStore 写文件会抛 [IOException]，界面的协程里没人接就会崩溃；令牌被服务器作废时
 * 每次启动都要写一次，会一直崩溃。这里接住：改动先留在内存里，这次运行期间照常有效，下次写成功时一起存下。
 *
 * 要告诉用户没存上的（登录）用 [updateOrThrow]。
 */
internal class MemoryFallbackDataStore<T>(
    private val store: DataStore<T>,
    /** 每次改动后按先后调用，参数是最新的内容。不能慢，也不能再改这份内容。 */
    private val onUpdated: (T) -> Unit = {},
) : DataStore<T> {

    private class Kept<T>(val value: T)

    /** 写失败过以后的最新内容，比文件里的新；没失败过时为 null。之后写成功了也接着用它，和文件里的一样。 */
    private val kept = MutableStateFlow<Kept<T>?>(null)
    private val writing = Mutex()

    override val data: Flow<T> = combine(store.data, kept) { stored, kept -> if (kept != null) kept.value else stored }
        .distinctUntilChanged()

    override suspend fun updateData(transform: suspend (t: T) -> T): T = update(transform, keepUnsaved = true)

    /** 存不下时抛 [IOException]，什么也不改。 */
    suspend fun updateOrThrow(transform: suspend (t: T) -> T): T = update(transform, keepUnsaved = false)

    private suspend fun update(transform: suspend (t: T) -> T, keepUnsaved: Boolean): T = writing.withLock {
        val current = kept.value
        var updated: Kept<T>? = null
        try {
            // 写到一半时调用的那一方取消了（离开了页面），DataStore 照样会写完：要等到结果，[kept] 才和文件一致
            val saved = withContext(NonCancellable) {
                store.updateData { stored ->
                    transform(if (current != null) current.value else stored).also { updated = Kept(it) }
                }
            }
            if (current != null) kept.value = Kept(saved)
            onUpdated(saved)
            saved
        } catch (e: IOException) {
            // 没算出新内容的是读文件出错
            val unsaved = updated ?: throw e
            if (!keepUnsaved) throw e
            Log.w(TAG, "Not saved, kept in memory", e)
            kept.value = unsaved
            onUpdated(unsaved.value)
            unsaved.value
        }
    }

    private companion object {
        const val TAG = "KoiData"
    }
}
