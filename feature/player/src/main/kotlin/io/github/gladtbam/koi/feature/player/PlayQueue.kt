package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.PlaybackRequest
import io.github.gladtbam.koi.core.model.QueuedItem
import io.github.gladtbam.koi.core.model.Session

/**
 * 手机发来的播放队列，现在放到第 [index] 个。按手机给的顺序放，手机上随机排好的也一样。变了就换一个新的。
 *
 * 平时只有正在播的这一个，等于没有队列：接下来放什么由 [UpNext] 去找，上一集问服务器。有好几个时前后都在队列里走，
 * 放完最后一个又和没有队列时一样。
 */
internal class PlayQueue private constructor(
    val items: List<QueuedItem>,
    private val index: Int,
    /** 连着跳过了几个放不了的。 */
    private val skipped: Int = 0,
    /** 是往前换过来的，放不了时也接着往前。 */
    private val backwards: Boolean = false,
) {
    val current: QueuedItem get() = items[index]
    val hasPrevious: Boolean get() = index > 0
    val hasNext: Boolean get() = index < items.lastIndex

    /** 后面还有哪些。 */
    val upcoming: List<String> get() = items.drop(index + 1).map { it.itemId }

    /** 刚跳过了放不了的，开始播放时要说一声。 */
    val hasSkipped: Boolean get() = skipped > 0

    /** 播正在播的这一个，从上次看到的地方开始。 */
    val request: PlaybackRequest get() = PlaybackRequest(itemId = current.itemId, resume = true)

    fun next(): PlayQueue? = if (hasNext) PlayQueue(items, index + 1) else null

    /** 换到分段影片的另一段 [itemId]：队列里下一个正好是它时往前走一个，放完不再放第二遍；不是时不动。 */
    fun toPart(itemId: String): PlayQueue = next()?.takeIf { it.current.itemId == itemId } ?: this

    fun previous(): PlayQueue? = if (hasPrevious) PlayQueue(items, index - 1, backwards = true) else null

    /**
     * 正在播的这一个放不了，换成下一个；是按“上一个”换过来的就再往前，前面没有了再往后。
     * 没有可换的，或者连着 [MAX_SKIPPED] 个都放不了时返回 null，不再试。
     */
    fun skip(): PlayQueue? = when {
        skipped >= MAX_SKIPPED -> null
        backwards && hasPrevious -> PlayQueue(items, index - 1, skipped + 1, backwards = true)
        hasNext -> PlayQueue(items, index + 1, skipped + 1)
        else -> null
    }

    /** 正在播的这一个放得了。 */
    fun started(): PlayQueue = if (skipped == 0 && !backwards) this else PlayQueue(items, index)

    /** 接着正在播的放 [itemIds]。 */
    fun addNext(itemIds: List<String>): PlayQueue = insert(index + 1, itemIds)

    /** 队列放完以后再放 [itemIds]。 */
    fun addLast(itemIds: List<String>): PlayQueue = insert(items.size, itemIds)

    /**
     * 在电视上另外选了 [itemId]：队列里有就挪到那里，没有就加在正在播的后面（[before] 时加在前面），放完它队列接着放。
     * 平时没有队列，换了也还是没有。
     */
    fun visit(itemId: String, before: Boolean = false): PlayQueue {
        if (items.size == 1) return single(itemId)
        // 同一个可能加了好几次，挪到最近的
        val nearest = items.indices.filter { items[it].itemId == itemId }.minByOrNull { kotlin.math.abs(it - index) }
        if (nearest != null) return PlayQueue(items, nearest)
        val position = if (before) index else index + 1
        return PlayQueue(insert(position, listOf(itemId)).items, position)
    }

    private fun insert(position: Int, itemIds: List<String>): PlayQueue {
        // 同一个条目可以加好几次，每次的编号都不同
        val firstNumber = items.maxOf { it.number } + 1
        val added = itemIds.mapIndexed { offset, itemId -> QueuedItem(firstNumber + offset, itemId) }
        return PlayQueue(items.take(position) + added + items.drop(position), index, skipped, backwards)
    }

    companion object {
        /** 整个队列都放不了时（比如手机发来的都是音乐），不一个个试到底。 */
        const val MAX_SKIPPED = 10

        fun single(itemId: String) = PlayQueue(listOf(QueuedItem(0, itemId)), 0)

        /** [request] 带来的队列；没带时只有它自己。 */
        fun of(request: PlaybackRequest): PlayQueue {
            if (request.queue.getOrNull(request.queueIndex) != request.itemId) return single(request.itemId)
            return PlayQueue(request.queue.mapIndexed(::QueuedItem), request.queueIndex)
        }
    }
}

/** 已经开始播的条目。 */
internal class StartedItem(val session: Session, val item: MediaItem) {
    /** 是单集时，它所属的剧。 */
    val seriesId: String? get() = item.seriesId.takeIf { item.type == MediaType.EPISODE }
}

/** 在电视上选了它：从上次看到的地方开始。 */
internal fun MediaItem.toRequest() = PlaybackRequest(itemId = id, startPositionMillis = resumePositionMillis ?: 0)
