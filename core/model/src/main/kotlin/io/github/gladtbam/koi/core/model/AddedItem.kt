package io.github.gladtbam.koi.core.model

import java.time.Instant

/** 媒体库里的一部电影、一集。[addedAt] 是服务器记的入库时间。 */
data class AddedItem(val item: MediaItem, val addedAt: Instant)
