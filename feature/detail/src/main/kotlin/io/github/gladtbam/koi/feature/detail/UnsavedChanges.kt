package io.github.gladtbam.koi.feature.detail

import io.github.gladtbam.koi.core.model.MediaItem

/**
 * 先在界面上改、再告诉服务器的一项，比如收藏。没存上时要退回最近一次存上的样子：
 * 连着按两下都没存上时，不是第二下之前的样子，那也没存上。
 *
 * 几次改动按先后一个接一个存，后面的有结果时前面的都已经有结果了，见 `UserDataActions`。
 */
internal class UnsavedChanges<T : Any> {
    private class Change<T>(val value: T, val before: Change<T>?) {
        var failed = false
    }

    private var last: Change<T>? = null

    /** 界面上从 [current] 改成 [value]。返回没存上时调用的：给出该退回的样子；后面又改过时为 null，等那一次的结果。 */
    fun change(current: T, value: T): () -> T? {
        // 界面上不是上一次改的样子了：退回过，或者从服务器读到了新的
        val before = last?.takeIf { it.value == current && !it.failed } ?: Change(current, before = null)
        val change = Change(value, before)
        last = change
        return {
            change.failed = true
            if (last === change) generateSequence(change) { it.before }.first { !it.failed }.value else null
        }
    }
}

/** 看过的标记和观看进度，改的时候一起变。 */
internal data class Watched(val played: Boolean, val progress: Float?, val resumePositionMillis: Long?)

internal fun MediaItem.watched() = Watched(played, progress, resumePositionMillis)

internal fun MediaItem.with(watched: Watched) = copy(
    played = watched.played,
    progress = watched.progress,
    resumePositionMillis = watched.resumePositionMillis,
)
