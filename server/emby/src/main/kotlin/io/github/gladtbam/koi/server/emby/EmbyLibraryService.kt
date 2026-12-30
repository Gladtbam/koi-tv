package io.github.gladtbam.koi.server.emby

import io.github.gladtbam.koi.core.model.BrowseLibrary
import io.github.gladtbam.koi.core.model.HomeLibrary
import io.github.gladtbam.koi.core.model.ItemLibrary
import io.github.gladtbam.koi.core.model.MediaLibraryService
import io.github.gladtbam.koi.core.model.SearchLibrary
import io.github.gladtbam.koi.core.model.SeriesLibrary
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Emby 的媒体库接口和 Jellyfin 同源，大部分只是参数写法不同。差别：没有“缺失的集”这个过滤参数，
 * 改按 LocationType 去掉；“接下来”接口不能排除看了一半的集，在这里去掉。各部分分别实现，见 [MediaLibraryService]。
 */
@Singleton
internal class EmbyLibraryService @Inject constructor(http: EmbyHttp) :
    MediaLibraryService,
    HomeLibrary by EmbyHomeLibrary(http),
    BrowseLibrary by EmbyBrowseLibrary(http),
    SeriesLibrary by EmbySeriesLibrary(http),
    SearchLibrary by EmbySearchLibrary(http),
    ItemLibrary by EmbyItemLibrary(http)
