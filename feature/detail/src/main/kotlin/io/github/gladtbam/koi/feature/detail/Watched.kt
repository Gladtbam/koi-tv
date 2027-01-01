package io.github.gladtbam.koi.feature.detail

import io.github.gladtbam.koi.core.model.MediaItem

/** 看过的标记和观看进度，改的时候一起变。 */
internal data class Watched(val played: Boolean, val progress: Float?, val resumePositionMillis: Long?)

internal fun MediaItem.watched() = Watched(played, progress, resumePositionMillis)

internal fun MediaItem.with(watched: Watched) = copy(
    played = watched.played,
    progress = watched.progress,
    resumePositionMillis = watched.resumePositionMillis,
)
