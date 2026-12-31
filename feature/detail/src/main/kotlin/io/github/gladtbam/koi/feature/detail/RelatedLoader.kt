package io.github.gladtbam.koi.feature.detail

import io.github.gladtbam.koi.core.data.CollectionIndex
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 详情页下面的预告片和花絮、所属合集和相似条目，在后台读，不挡详情页。 */
internal class RelatedLoader(
    private val libraryService: MediaLibraryService,
    private val relatedTitles: RelatedTitles,
    private val scope: CoroutineScope,
) {
    private val _items = MutableStateFlow(RelatedItems())
    val items: StateFlow<RelatedItems> = _items.asStateFlow()

    private var job: Job? = null

    /**
     * 读所属合集和相似条目，只有电影、剧集和视频有。读不到的部分保留原来的
     * （第一次读就是空的，页面上不显示）。
     *
     * 合集放在最后：第一次要把账号的全部合集读一遍（见 [CollectionIndex]），不能挡着前面的，也不和它们抢着请求。
     *
     * [keepSimilar] 为 true 时相似的还是现在这几部，只重新读观看状态：服务器把一样像的随机排，每次请求都不一样，
     * 用户可能正看着这一行。
     */
    fun load(session: Session, item: MediaItem, keepSimilar: Boolean = false) {
        if (item.type !in RELATED_TYPES) return
        job?.cancel()
        job = scope.launch {
            val shown = _items.value.similar.takeIf { keepSimilar && it.isNotEmpty() }
            val similar = async {
                if (shown == null) {
                    relatedTitles.similar(session, item.id)
                } else {
                    libraryService.itemsByIds(
                        session,
                        shown.map { it.id },
                    )
                }
            }
            val extras = async { libraryService.extras(session, item.id) }
            val similarItems = (similar.await() as? ServerResult.Success)?.value
            val extraItems = (extras.await() as? ServerResult.Success)?.value
            _items.update { current ->
                current.copy(
                    extras = extraItems ?: current.extras,
                    similar = similarItems?.filter { it.type in RelatedTitles.OPENABLE_TYPES } ?: current.similar,
                )
            }
            val collections = relatedTitles.collections(session, item.id) ?: return@launch
            _items.update { it.copy(collections = collections) }
        }
    }

    private companion object {
        /** 有所属合集和相似条目的类型。单集和季跟着剧集，不单独列。 */
        val RELATED_TYPES = setOf(MediaType.MOVIE, MediaType.SERIES, MediaType.VIDEO)
    }
}
