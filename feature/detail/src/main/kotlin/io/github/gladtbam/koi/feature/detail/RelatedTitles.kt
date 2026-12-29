package io.github.gladtbam.koi.feature.detail

import io.github.gladtbam.koi.core.data.CollectionIndex
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import javax.inject.Inject
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** 条目所在的一个合集和合集里的其他条目，按年份从早到晚。 */
data class CollectionRow(val collection: MediaItem, val items: List<MediaItem>)

/** 和一部片有关的其他作品：同一合集里的、服务器觉得相似的。详情页和“接着看什么”共用。 */
class RelatedTitles @Inject constructor(
    private val libraryService: MediaLibraryService,
    private val collectionIndex: CollectionIndex,
) {
    /** 相似的作品，可能有打不开的类型（文件夹等），见 [OPENABLE_TYPES]。 */
    suspend fun similar(session: Session, itemId: String): ServerResult<List<MediaItem>> =
        libraryService.similarItems(session, itemId, SIMILAR_LIMIT)

    /** 每个包含它的合集一行，列出合集里的其他条目；合集的索引读不到时为 null。 */
    suspend fun collections(session: Session, itemId: String): List<CollectionRow>? {
        val containing = (collectionIndex.collectionsContaining(session, itemId) as? ServerResult.Success)?.value
            ?: return null
        return coroutineScope {
            containing.take(MAX_COLLECTION_ROWS).map { contents ->
                async {
                    val others = contents.itemIds.filter { it != itemId }
                    if (others.isEmpty()) return@async null
                    (libraryService.itemsByIds(session, others) as? ServerResult.Success)?.value
                        ?.filter { it.type in OPENABLE_TYPES }
                        ?.takeIf { it.isNotEmpty() }
                        ?.let { CollectionRow(contents.collection, it) }
                }
            }.awaitAll().filterNotNull()
        }
    }

    internal companion object {
        /** 能打开详情页的类型；文件夹之类的不放进卡片行。 */
        val OPENABLE_TYPES =
            setOf(MediaType.MOVIE, MediaType.SERIES, MediaType.SEASON, MediaType.EPISODE, MediaType.VIDEO)

        const val SIMILAR_LIMIT = 16

        /** 一部电影同时在好几个合集里时，最多列这么多个。 */
        const val MAX_COLLECTION_ROWS = 3
    }
}
