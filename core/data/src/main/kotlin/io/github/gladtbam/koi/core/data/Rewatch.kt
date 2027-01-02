package io.github.gladtbam.koi.core.data

import kotlinx.serialization.Serializable

/** 正在重看的一部剧，以及最近放的是哪一集；服务器上看过的标记不动。最近看的排在最后。 */
@Serializable
data class Rewatch(
    val seriesId: String,
    /** 分段的单集是第一段的 ID，也就是服务器列出的那个。 */
    val episodeId: String,
    /** 季号和集号，[episodeId] 在服务器上找不到时（换了文件）按它们找。 */
    val seasonNumber: Int?,
    val episodeNumber: Int?,
    /** 这一集看完了，接下来是它后面的一集；没看完时接下来还是它。 */
    val finished: Boolean,
    /** 什么时候放的，按电视的时钟。 */
    val watchedAtMillis: Long,
)

/** 每个账号最多记这么多部正在重看的剧，再多时忘掉最久没看的。首页每次刷新都要问服务器这几部各看到哪了。 */
internal const val MAX_REWATCHES = 10

internal val RewatchesSerializer =
    StoredJsonSerializer(
        StoredAccountLists.serializer(Rewatch.serializer()),
        StoredAccountLists(),
        "正在重看的剧",
    )
