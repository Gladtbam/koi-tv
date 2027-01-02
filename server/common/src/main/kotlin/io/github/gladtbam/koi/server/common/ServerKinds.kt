package io.github.gladtbam.koi.server.common

import io.github.gladtbam.koi.core.model.LibraryType
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.model.PersonKind
import io.github.gladtbam.koi.core.model.SearchCategory

// 两种服务器的类型名字一样。Jellyfin 的 SDK 里是枚举，用 serialName

fun String?.toPersonKind(): PersonKind = when (this) {
    "Actor" -> PersonKind.ACTOR
    "GuestStar" -> PersonKind.GUEST_STAR
    "Director" -> PersonKind.DIRECTOR
    "Writer" -> PersonKind.WRITER
    "Producer" -> PersonKind.PRODUCER
    "Composer" -> PersonKind.COMPOSER
    "Creator" -> PersonKind.CREATOR
    else -> PersonKind.OTHER
}

/** 这类条目在搜索页上归到哪一类；搜索页不列的类型为 null。 */
fun String?.toSearchCategory(): SearchCategory? = when (this) {
    "Movie" -> SearchCategory.MOVIES
    "Series" -> SearchCategory.SERIES
    "Episode" -> SearchCategory.EPISODES
    "Video", "MusicVideo" -> SearchCategory.VIDEOS
    "BoxSet" -> SearchCategory.COLLECTIONS
    else -> null
}

fun String?.toMediaType(): MediaType = when (this) {
    "Movie" -> MediaType.MOVIE
    "Series" -> MediaType.SERIES
    "Season" -> MediaType.SEASON
    "Episode" -> MediaType.EPISODE
    "Video", "MusicVideo", "Trailer" -> MediaType.VIDEO
    "Folder", "CollectionFolder", "BoxSet", "UserView" -> MediaType.FOLDER
    else -> MediaType.OTHER
}

fun String?.toLibraryType(): LibraryType = when (this?.lowercase()) {
    "movies" -> LibraryType.MOVIES
    "tvshows" -> LibraryType.TV_SHOWS
    "homevideos" -> LibraryType.HOME_VIDEOS
    "musicvideos" -> LibraryType.MUSIC_VIDEOS
    // 没有指定类型或者“混合内容”的库
    null, "", "mixed", "unknown", "folders" -> LibraryType.MIXED
    "music" -> LibraryType.MUSIC
    "books" -> LibraryType.BOOKS
    "photos" -> LibraryType.PHOTOS
    "livetv" -> LibraryType.LIVE_TV
    "playlists" -> LibraryType.PLAYLISTS
    "boxsets" -> LibraryType.COLLECTIONS
    else -> LibraryType.OTHER
}
