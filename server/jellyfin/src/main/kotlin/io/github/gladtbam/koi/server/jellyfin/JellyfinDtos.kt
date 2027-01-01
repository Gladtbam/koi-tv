@file:UseSerializers(UUIDSerializer::class, DateTimeSerializer::class)

package io.github.gladtbam.koi.server.jellyfin

import io.github.gladtbam.koi.core.model.Session
import io.github.gladtbam.koi.core.model.TitleFacet
import io.github.gladtbam.koi.server.common.countFacets
import java.time.LocalDateTime
import java.util.UUID
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.get
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.LocationType
import org.jellyfin.sdk.model.api.UserItemDataDto
import org.jellyfin.sdk.model.serializer.DateTimeSerializer
import org.jellyfin.sdk.model.serializer.UUIDSerializer

/**
 * 列表里的一项，只有卡片和名称表用得到的字段。
 *
 * 不用 SDK 的 [BaseItemDto]：它有一百五十多个字段，同样的回应解析起来要多花几倍时间（在模拟器上量，100 项约 4 毫秒对 1 毫秒），
 * 列表越长、盒子越弱越明显。详情页一次只读一项，照旧用它。
 */
@Serializable
internal data class CardItemDto(
    @SerialName("Id") val id: UUID,
    @SerialName("Type") val type: BaseItemKind,
    @SerialName("Name") val name: String? = null,
    /** 请求里要带 fields=OriginalTitle 才有。 */
    @SerialName("OriginalTitle") val originalTitle: String? = null,
    /** 排序用的名称，请求里要带 fields=SortName 才有。 */
    @SerialName("SortName") val sortName: String? = null,
    /** 请求里要带 fields=Overview 才有。 */
    @SerialName("Overview") val overview: String? = null,
    @SerialName("CommunityRating") val communityRating: Float? = null,
    /** 剧集里一共有几集，请求里要带 fields=RecursiveItemCount 才有。 */
    @SerialName("RecursiveItemCount") val recursiveItemCount: Int? = null,
    /** 剧集是连载中还是完结了。 */
    @SerialName("Status") val status: String? = null,
    @SerialName("SeriesId") val seriesId: UUID? = null,
    @SerialName("SeriesName") val seriesName: String? = null,
    @SerialName("SeasonId") val seasonId: UUID? = null,
    @SerialName("SeasonName") val seasonName: String? = null,
    @SerialName("IndexNumber") val indexNumber: Int? = null,
    @SerialName("IndexNumberEnd") val indexNumberEnd: Int? = null,
    @SerialName("ParentIndexNumber") val parentIndexNumber: Int? = null,
    @SerialName("ProductionYear") val productionYear: Int? = null,
    @SerialName("PremiereDate") val premiereDate: LocalDateTime? = null,
    /** 入库时间，请求里要带 fields=DateCreated 才有。 */
    @SerialName("DateCreated") val dateCreated: LocalDateTime? = null,
    @SerialName("LocationType") val locationType: LocationType? = null,
    @SerialName("RunTimeTicks") val runTimeTicks: Long? = null,
    /** 影片分成几个文件时才有。 */
    @SerialName("PartCount") val partCount: Int? = null,
    @SerialName("UserData") val userData: CardUserDataDto? = null,
    @SerialName("ImageTags") val imageTags: Map<ImageType, String>? = null,
    @SerialName("BackdropImageTags") val backdropImageTags: List<String>? = null,
    @SerialName("ParentLogoItemId") val parentLogoItemId: UUID? = null,
    @SerialName("ParentLogoImageTag") val parentLogoImageTag: String? = null,
    @SerialName("ParentThumbItemId") val parentThumbItemId: UUID? = null,
    @SerialName("ParentThumbImageTag") val parentThumbImageTag: String? = null,
    @SerialName("ParentBackdropItemId") val parentBackdropItemId: UUID? = null,
    @SerialName("ParentBackdropImageTags") val parentBackdropImageTags: List<String>? = null,
    @SerialName("SeriesPrimaryImageTag") val seriesPrimaryImageTag: String? = null,
    @SerialName("ImageBlurHashes") val imageBlurHashes: Map<ImageType, Map<String, String>>? = null,
)

@Serializable
internal data class CardUserDataDto(
    @SerialName("PlaybackPositionTicks") val playbackPositionTicks: Long = 0,
    @SerialName("PlayedPercentage") val playedPercentage: Double? = null,
    @SerialName("Played") val played: Boolean = false,
    @SerialName("IsFavorite") val isFavorite: Boolean = false,
    @SerialName("UnplayedItemCount") val unplayedItemCount: Int? = null,
    @SerialName("LastPlayedDate") val lastPlayedDate: LocalDateTime? = null,
)

/** 只有类型和制作公司的一部作品，算各有多少部用，见 [countFacets]。 */
@Serializable
internal data class FacetedItemDto(
    @SerialName("GenreItems") val genres: List<NamedItemDto>? = null,
    @SerialName("Studios") val studios: List<NamedItemDto>? = null,
) {
    fun facets(): List<TitleFacet> =
        genres.orEmpty().map { TitleFacet(TitleFacet.Kind.GENRE, it.id.toString(), it.name.orEmpty()) } +
            studios.orEmpty().map { TitleFacet(TitleFacet.Kind.STUDIO, it.id.toString(), it.name.orEmpty()) }
}

@Serializable
internal data class NamedItemDto(@SerialName("Id") val id: UUID, @SerialName("Name") val name: String? = null)

@Serializable
internal data class FacetedPageDto(@SerialName("Items") val items: List<FacetedItemDto> = emptyList())

@Serializable
internal data class CardPageDto(
    @SerialName("Items") val items: List<CardItemDto> = emptyList(),
    @SerialName("TotalRecordCount") val totalRecordCount: Int = 0,
)

/**
 * 以登录的用户请求 [path]，回应是 { Items: [...] }。[query] 的参数名和 SDK 里同一个接口的一样，值为 null 的不发。
 * 改了请求要跟着改测试资源里的 `jellyfin-requests.txt`。
 */
internal suspend fun ApiClient.cards(session: Session, path: String, query: Map<String, Any?>): CardPageDto =
    get<CardPageDto>(path, queryParameters = query + ("userId" to session.userId)).content

/** 同 [cards]，给直接返回数组的接口用。 */
internal suspend fun ApiClient.cardList(
    session: Session,
    path: String,
    query: Map<String, Any?> = emptyMap(),
): List<CardItemDto> = get<List<CardItemDto>>(path, queryParameters = query + ("userId" to session.userId)).content

/** 详情里的条目也按卡片的规则显示名称、进度和图片。 */
internal fun BaseItemDto.toCard(): CardItemDto = CardItemDto(
    id = id,
    type = type,
    name = name,
    originalTitle = originalTitle,
    sortName = sortName,
    overview = overview,
    seriesId = seriesId,
    seriesName = seriesName,
    seasonId = seasonId,
    seasonName = seasonName,
    indexNumber = indexNumber,
    indexNumberEnd = indexNumberEnd,
    parentIndexNumber = parentIndexNumber,
    productionYear = productionYear,
    premiereDate = premiereDate,
    dateCreated = dateCreated,
    locationType = locationType,
    runTimeTicks = runTimeTicks,
    userData = userData?.toCard(),
    imageTags = imageTags,
    backdropImageTags = backdropImageTags,
    parentLogoItemId = parentLogoItemId,
    parentLogoImageTag = parentLogoImageTag,
    parentThumbItemId = parentThumbItemId,
    parentThumbImageTag = parentThumbImageTag,
    parentBackdropItemId = parentBackdropItemId,
    parentBackdropImageTags = parentBackdropImageTags,
    seriesPrimaryImageTag = seriesPrimaryImageTag,
    imageBlurHashes = imageBlurHashes,
)

private fun UserItemDataDto.toCard() = CardUserDataDto(
    playbackPositionTicks = playbackPositionTicks,
    playedPercentage = playedPercentage,
    played = played,
    isFavorite = isFavorite,
    unplayedItemCount = unplayedItemCount,
    lastPlayedDate = lastPlayedDate,
)
