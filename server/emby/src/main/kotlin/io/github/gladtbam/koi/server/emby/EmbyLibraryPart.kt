package io.github.gladtbam.koi.server.emby

import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session

/** 媒体库的几部分共用的：向服务器请求，出错时怎么算。 */
internal abstract class EmbyLibraryPart(protected val http: EmbyHttp) {

    protected suspend fun items(session: Session, path: String, query: Map<String, Any?> = emptyMap()): ItemsResultDto =
        EmbyJson.decodeFromString(http.get(session, path, query))

    protected suspend fun <T> call(
        session: Session,
        notFound: ServerError = ServerError.UNKNOWN,
        block: suspend () -> ServerResult<T>,
    ): ServerResult<T> = callEmby(TAG, notFound = notFound, block = block)

    private companion object {
        const val TAG = "EmbyLibraryService"
    }
}

/** 卡片要用的字段：电影和剧集的卡片下面显示年份，也可以写评分。Emby 的列表默认不带，要明确请求。 */
internal const val CARD_FIELDS = "ProductionYear,OriginalTitle,CommunityRating"

/** 列表里可能有剧集时再加上：一共有几集，是不是还在连载。 */
internal const val WORK_FIELDS = "$CARD_FIELDS,RecursiveItemCount,Status"

/** 卡片用得到的图片类型（其他类型的图片标签不用下载）和字段。另外要字段时接在 [CARD_FIELDS] 后面，不要盖掉它。 */
internal val CARD_QUERY: Map<String, Any?> = mapOf(
    "EnableUserData" to true,
    "EnableImageTypes" to "Primary,Thumb,Backdrop",
    "ImageTypeLimit" to 1,
    "Fields" to WORK_FIELDS,
)

/** 列合集：不写里面有几集，服务器要逐个数，不用要。 */
internal val COLLECTIONS_QUERY = CARD_QUERY + ("Fields" to CARD_FIELDS)

/** 只要名称或者 ID，不要图片和观看记录。 */
internal val NAMES_QUERY = mapOf("EnableImages" to false, "EnableUserData" to false, "EnableTotalRecordCount" to false)
