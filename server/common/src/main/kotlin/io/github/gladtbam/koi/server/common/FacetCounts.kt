package io.github.gladtbam.koi.server.common

import io.github.gladtbam.koi.core.model.FacetCount
import io.github.gladtbam.koi.core.model.TitleFacet

/** 一次最多读这么多部：再多，弱设备上解析一次占的内存太多。 */
const val FACET_PAGE_SIZE = 1000

/**
 * 把媒体库里的作品分几次读出来，数每种类型、每家制作公司各有多少部。
 * [page] 从第 start 部开始读最多 [FACET_PAGE_SIZE] 部，返回每一部的类型和制作公司。
 *
 * 不用服务器给的数：Emby 不给；Jellyfin 10.11 每一种给的都是整个库的总数，12.0 才改对。
 */
suspend fun countFacets(page: suspend (start: Int) -> List<List<TitleFacet>>): List<FacetCount> {
    val counts = LinkedHashMap<Pair<TitleFacet.Kind, String>, FacetCount>()
    var start = 0
    do {
        val works = page(start)
        for (work in works) {
            // 一部作品里重复写的只算一次
            for (facet in work.filter { it.name.isNotBlank() }.distinctBy { it.kind to it.id }) {
                val key = facet.kind to facet.id
                counts[key] = counts[key]?.let { it.copy(count = it.count + 1) } ?: FacetCount(facet, 1)
            }
        }
        start += works.size
    } while (works.size >= FACET_PAGE_SIZE)
    return counts.values.toList()
}
