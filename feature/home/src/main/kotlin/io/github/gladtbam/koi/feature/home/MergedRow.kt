package io.github.gladtbam.koi.feature.home

import io.github.gladtbam.koi.core.data.NextUp
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.WatchHistoryPage

/** “继续观看”和“接下来”合成的一行。 */
internal class MergedRow(private val nextUp: NextUp) {
    /** 上一次读时，哪几部分没读到。 */
    private var missedBefore = emptySet<Int>()

    /**
     * 有一边、或者观看历史没读到时，原来有这一行（[hasOld]）就留着原来的，没有就先显示读到的。
     * 同一部分接着又没读到时不再留：服务器在这个接口上一直出错的话，这一行会从此不再更新。
     */
    suspend fun of(
        session: Session,
        resume: ServerResult<List<MediaItem>>?,
        following: ServerResult<List<MediaItem>>?,
        history: ServerResult<WatchHistoryPage>?,
        hasOld: Boolean,
    ): ServerResult<List<MediaItem>>? {
        val failed = listOf(resume, following, history).withIndex().filter { it.value.failedForNow }
        val missed = failed.mapTo(mutableSetOf()) { it.index }
        val keepsOld = hasOld && missed.isNotEmpty() && (resume.failedForNow || !missedBefore.containsAll(missed))
        missedBefore = missed
        if (resume == null || keepsOld) return failed.firstOrNull()?.value as? ServerResult.Failure
        return ServerResult.Success(
            nextUp.merge(
                session = session,
                resume = (resume as? ServerResult.Success)?.value.orEmpty(),
                nextUp = (following as? ServerResult.Success)?.value.orEmpty(),
                history = (history as? ServerResult.Success)?.value?.items.orEmpty(),
            ),
        )
    }
}
