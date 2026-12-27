package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.ServerResult
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 剧集的原名。单集只带所属剧集的译名，要显示原名时按剧集 ID 另外问服务器：卡片出现时调用 [need]，
 * 同时出现的攒在一起问一次，问过的不再问。只在内存里，换服务器后重新来。
 */
@Singleton
class SeriesOriginalTitles @Inject constructor(
    private val library: MediaLibraryService,
    private val sessions: SessionRepository,
    @ApplicationScope private val scope: CoroutineScope,
) {
    private val _titles = MutableStateFlow(emptyMap<String, String>())

    /** 剧集 ID 到原名；没有原名、和译名一样、还没问到的都不在里面。 */
    val titles: StateFlow<Map<String, String>> = _titles.asStateFlow()

    private val lock = Any()
    private var wanted = emptySet<String>()

    /** [asked] 是在哪台服务器上问过的：不同的服务器可能用同样的 ID。 */
    private var server: String? = null
    private var asked = emptySet<String>()

    /** 要显示剧集 [seriesId] 的原名，问到后出现在 [titles] 里。 */
    fun need(seriesId: String) {
        synchronized(lock) {
            val scheduled = wanted.isNotEmpty()
            wanted = wanted + seriesId
            if (scheduled) return
        }
        scope.launch {
            delay(GATHER_MS)
            ask()
        }
    }

    private suspend fun ask() {
        val session = sessions.activeSession.first()
        val ids = synchronized(lock) {
            val all = wanted
            wanted = emptySet()
            if (server != session?.server?.id) {
                server = session?.server?.id
                asked = emptySet()
                _titles.value = emptyMap()
            }
            (all - asked).also { asked = asked + it }
        }
        if (session == null) return
        for (chunk in ids.chunked(MAX_IDS)) {
            val result = library.itemsByIds(session, chunk)
            synchronized(lock) {
                if (server != session.server.id) return
                when (result) {
                    is ServerResult.Success ->
                        _titles.value += result.value.mapNotNull { item -> item.originalTitle?.let { item.id to it } }
                    // 下次再显示到时重新问
                    is ServerResult.Failure -> asked = asked - chunk.toSet()
                }
            }
        }
    }

    private companion object {
        /** 一页卡片几乎同时出现，等这么久就都到齐了。 */
        const val GATHER_MS = 50L

        /** 一次最多问几部，ID 写在地址里，不能太长。 */
        const val MAX_IDS = 50
    }
}
