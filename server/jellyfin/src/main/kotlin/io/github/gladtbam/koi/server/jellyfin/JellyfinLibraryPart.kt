package io.github.gladtbam.koi.server.jellyfin

import io.github.gladtbam.koi.core.model.ServerError
import io.github.gladtbam.koi.core.model.ServerResult
import io.github.gladtbam.koi.core.model.Session
import java.util.UUID
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.ItemFields

/** 媒体库的几部分共用的：向服务器请求，出错时怎么算。 */
internal abstract class JellyfinLibraryPart(private val clients: JellyfinClients) {

    protected suspend fun <T> call(
        session: Session,
        notFound: ServerError = ServerError.UNKNOWN,
        block: suspend (ApiClient) -> ServerResult<T>,
    ): ServerResult<T> = clients.call(session, TAG, notFound, block)

    protected val Session.userUuid: UUID get() = UUID.fromString(userId)

    private companion object {
        const val TAG = "JellyfinLibraryService"
    }
}

/** 卡片的列表都带上：要观看记录、原名和剧集有几集，图片只要卡片用得到的几种，各一张。另外要字段的是单集列表，用不到这两个。 */
internal val CARD_QUERY = mapOf(
    "enableUserData" to true,
    "enableImageTypes" to listOf(ImageType.PRIMARY, ImageType.THUMB, ImageType.BACKDROP),
    "imageTypeLimit" to 1,
    "fields" to listOf(ItemFields.ORIGINAL_TITLE, ItemFields.RECURSIVE_ITEM_COUNT),
)

/** 同上，给 /Items 这几个接口用。 */
internal val ITEMS_CARD_QUERY = CARD_QUERY + ("enableImages" to true)

/** 列合集：不写里面有几集，服务器要逐个数，不用要。 */
internal val COLLECTIONS_QUERY = ITEMS_CARD_QUERY + ("fields" to listOf(ItemFields.ORIGINAL_TITLE))

/** 只要名称或者 ID，不要图片和观看记录。 */
internal val NAMES_QUERY = mapOf("enableImages" to false, "enableUserData" to false, "enableTotalRecordCount" to false)
