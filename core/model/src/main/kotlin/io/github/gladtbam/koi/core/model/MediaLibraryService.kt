package io.github.gladtbam.koi.core.model

/**
 * 读取媒体库内容。
 *
 * 界面只依赖这个接口，Jellyfin 和以后的 Emby 各自实现一份。
 * 令牌失效时返回 [ServerError.SESSION_EXPIRED]，调用方应当退出登录。
 */
interface MediaLibraryService {

    /** 用户可以访问的媒体库，按服务器上设置的顺序。 */
    suspend fun libraries(session: Session): ServerResult<List<MediaLibrary>>

    /** 看到一半的视频，最近看过的在前。 */
    suspend fun resumeItems(session: Session, limit: Int): ServerResult<List<MediaItem>>

    /** 正在追的剧接下来该看的一集。不含已经看了一半的集，它们在 [resumeItems] 里。 */
    suspend fun nextUp(session: Session, limit: Int): ServerResult<List<MediaItem>>

    /** 某个媒体库最近添加的内容，同一部剧的多集合并成一项。 */
    suspend fun latestItems(session: Session, library: MediaLibrary, limit: Int): ServerResult<List<MediaItem>>
}
