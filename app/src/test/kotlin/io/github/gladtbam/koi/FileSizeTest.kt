package io.github.gladtbam.koi

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 每个文件都不能太长，免得又长成什么都管的大文件。新功能单独成类、带着测试；实在要加几行时，先从里面拆点东西出去。
 *
 * 所有模块的上限都在这里。上限只往下调：拆小了以后改成现在的行数。
 */
class FileSizeTest {

    /** [exceptions] 是单独定的：还没拆的大文件，或者特意要小的，各自不能再长。 */
    private class Limits(val limit: Int = LIMIT, val exceptions: Map<String, Int> = emptyMap())

    /** 没列出的模块，每个文件最多 [LIMIT] 行。 */
    private val limits = mapOf(
        "app" to Limits(
            exceptions = mapOf(
                "ServerRouting.kt" to 461,
                "KoiNavigation.kt" to 380,
            ),
        ),
        "core/data" to Limits(
            exceptions = mapOf(
                "LanServer.kt" to 461,
                "ServerAddresses.kt" to 457,
                "SyncPlay.kt" to 446,
                "GitHubUpdates.kt" to 409,
                "SettingsSync.kt" to 387,
                "PlaybackMemoryRepository.kt" to 374,
                "UpnpService.kt" to 350,
                "FallbackFonts.kt" to 349,
                "ImportedFonts.kt" to 324,
                "StoredSessions.kt" to 148,
                "DataStoreSessionRepository.kt" to 118,
                "DataStoreServerAddressStore.kt" to 68,
                "DataStoreAccountStore.kt" to 60,
                "DataStoreRouteSettings.kt" to 55,
            ),
        ),
        "core/ui" to Limits(
            exceptions = mapOf(
                "MediaCards.kt" to 389,
            ),
        ),
        "feature/detail" to Limits(
            exceptions = mapOf(
                "EpisodeRow.kt" to 302,
            ),
        ),
        "feature/home" to Limits(
            limit = 200,
            exceptions = mapOf(
                "HomeScreen.kt" to 298,
                "HomeRowsLoader.kt" to 278,
            ),
        ),
        "feature/library" to Limits(
            exceptions = mapOf(
                "FilterPanel.kt" to 358,
                "LibraryScreen.kt" to 335,
                "ItemGrid.kt" to 317,
                "WatchHistoryScreen.kt" to 310,
                "LibraryViewModel.kt" to 224,
            ),
        ),
        "feature/login" to Limits(
            exceptions = mapOf(
                "ServerSelectScreen.kt" to 365,
            ),
        ),
        "feature/player" to Limits(
            exceptions = mapOf(
                "PlayerViewModel.kt" to 803,
                "PlayerControls.kt" to 523,
                "PlaybackInfoPanel.kt" to 520,
                "CastViewModel.kt" to 511,
                "PlayerUiState.kt" to 460,
                "PlayerScreen.kt" to 444,
                "OsdRows.kt" to 357,
                "ItemSwitcher.kt" to 327,
                "SourceSwitcher.kt" to 304,
            ),
        ),
        "feature/search" to Limits(
            limit = 200,
            exceptions = mapOf(
                "SearchScreen.kt" to 307,
                "SearchViewModel.kt" to 224,
            ),
        ),
        "feature/settings" to Limits(
            exceptions = mapOf(
                "SettingEntries.kt" to 544,
                "FontsScreen.kt" to 442,
                "AccountSettingsPage.kt" to 366,
                "PlaybackSettingsPage.kt" to 339,
                "FontRulesSections.kt" to 327,
                "TextSubtitleStyleScreen.kt" to 319,
                "HomeLayoutScreen.kt" to 312,
            ),
        ),
        "server/emby" to Limits(
            limit = 280,
            exceptions = mapOf(
                "EmbyMappers.kt" to 467,
                "EmbyPlaybackService.kt" to 429,
                "EmbyDtos.kt" to 365,
                "EmbyRemoteControl.kt" to 307,
                "EmbyHttp.kt" to 305,
            ),
        ),
        "server/jellyfin" to Limits(
            exceptions = mapOf(
                "JellyfinPlaybackService.kt" to 541,
                "JellyfinMappers.kt" to 436,
                "JellyfinBrowseLibrary.kt" to 312,
            ),
        ),
        "player/engine" to Limits(
            exceptions = mapOf(
                "AssPrerenderer.kt" to 564,
                "AssOverlayRenderer.kt" to 440,
                "DiskBuffer.kt" to 410,
                "KoiPlayback.kt" to 360,
                "ServerHttpDataSource.kt" to 355,
                "DeviceDecoderSupport.kt" to 344,
                "KoiMatroskaExtractor.kt" to 336,
                "FrameAdvancer.kt" to 325,
                "KoiPlayerFactory.kt" to 303,
            ),
        ),
        "player/ffmpeg" to Limits(
            exceptions = mapOf(
                "FfmpegVideoDecoder.kt" to 601,
                "VideoGlPresenter.kt" to 410,
            ),
        ),
    )

    private val root = File("..").canonicalFile

    private fun sources(module: String): List<File> =
        root.resolve("$module/src/main/kotlin").walk().filter { it.extension == "kt" }.toList()

    @Test
    fun `文件不会越来越长`() {
        val modules = Regex("""^include\("(.+)"\)""", RegexOption.MULTILINE)
            .findAll(root.resolve("settings.gradle.kts").readText())
            .map { it.groupValues[1].removePrefix(":").replace(':', '/') }.toList()
        assertEquals("上限里有已经不在的模块", emptySet<String>(), limits.keys - modules.toSet())
        val tooLong = modules.flatMap { module ->
            val own = limits[module] ?: Limits()
            sources(module).mapNotNull { file ->
                val lines = file.readLines().size
                val limit = own.exceptions[file.name] ?: own.limit
                "$module 的 ${file.name} 有 $lines 行，最多 $limit 行".takeIf { lines > limit }
            }
        }
        assertTrue("把新加的单独成类，不要调高上限：\n${tooLong.joinToString("\n")}", tooLong.isEmpty())
    }

    @Test
    fun `单独定了上限的文件都还在`() {
        for ((module, own) in limits) {
            val names = sources(module).map { it.name }.toSet()
            assertEquals("$module 的上限里有已经不在的文件", emptySet<String>(), own.exceptions.keys - names)
        }
    }

    private companion object {
        const val LIMIT = 300
    }
}
