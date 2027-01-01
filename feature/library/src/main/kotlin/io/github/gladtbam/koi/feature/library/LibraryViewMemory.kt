package io.github.gladtbam.koi.feature.library

import io.github.gladtbam.koi.core.data.HomeRowView
import io.github.gladtbam.koi.core.data.LibraryView
import io.github.gladtbam.koi.core.data.LibraryViewRepository
import io.github.gladtbam.koi.core.data.SessionRepository
import io.github.gladtbam.koi.core.model.TitleFacet
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * 媒体库页打开时用哪种排序、筛选和布局，选了以后记不记。
 *
 * 媒体库用上次选的。看同类的页面（[facet]）和从首页的一行打开的（[opened]），布局跟着所在的媒体库，
 * 排序和筛选每次都从默认的、那一行的开始，改了也不影响媒体库的。从首页打开的不把合集合成一张：合集按它自己的日期排，
 * 老合集里新加的电影就不在前面了，和那一行对不上。
 */
internal class LibraryViewMemory(
    private val sessions: SessionRepository,
    private val libraryViews: LibraryViewRepository,
    private val parentId: String,
    private val facet: TitleFacet?,
    private val opened: HomeRowView?,
) {
    private val isLibrary = facet == null && opened == null

    suspend fun restore(): LibraryView {
        val session = sessions.activeSession.first() ?: return LibraryView()
        val view = libraryViews.view(session.key, parentId)
        if (isLibrary) return view
        val start = opened ?: HomeRowView()
        return LibraryView(
            start.sort,
            start.filter,
            view.layout,
            start.reversed,
            groupCollections = if (opened != null) false else null,
        )
    }

    /** 全部媒体库里的某一类（[parentId] 是空的）没有媒体库可跟，单独记布局。选完马上离开页面也要存上。 */
    suspend fun remember(chosen: LibraryView) {
        if (!isLibrary && parentId.isNotEmpty()) return
        val session = sessions.activeSession.first() ?: return
        withContext(NonCancellable) {
            libraryViews.remember(session.key, parentId, if (isLibrary) chosen else LibraryView(layout = chosen.layout))
        }
    }
}
