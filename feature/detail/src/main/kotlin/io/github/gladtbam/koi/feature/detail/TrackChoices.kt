package io.github.gladtbam.koi.feature.detail

import io.github.gladtbam.koi.core.data.AutomaticTracks
import io.github.gladtbam.koi.core.data.PlaybackMemoryRepository
import io.github.gladtbam.koi.core.data.PlaybackSettings
import io.github.gladtbam.koi.core.data.PlaybackSettingsRepository
import io.github.gladtbam.koi.core.data.TrackOrders
import io.github.gladtbam.koi.core.data.TrackPreference
import io.github.gladtbam.koi.core.data.VersionChooser
import io.github.gladtbam.koi.core.data.VersionTraits
import io.github.gladtbam.koi.core.data.subtitles.LocalSubtitle
import io.github.gladtbam.koi.core.data.subtitles.LocalSubtitles
import io.github.gladtbam.koi.core.data.subtitles.SubtitleItem
import io.github.gladtbam.koi.core.data.subtitles.withLocalSubtitles
import io.github.gladtbam.koi.core.data.trackPreferenceGroup
import io.github.gladtbam.koi.core.data.traits
import io.github.gladtbam.koi.core.model.ItemDetail
import io.github.gladtbam.koi.core.model.MediaVersion
import io.github.gladtbam.koi.core.model.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 电影、单集和视频页上选的版本、音轨和字幕：打开时自动选好，用户换了按剧记下，从播放页回来再照新的选。
 */
internal class TrackChoices(
    private val page: DetailPage,
    private val playbackMemory: PlaybackMemoryRepository,
    private val playbackSettings: PlaybackSettingsRepository,
    private val localSubtitles: LocalSubtitles,
    private val versionChooser: VersionChooser,
    /** 按首选语言排音轨和字幕的列表。 */
    private val trackOrders: TrackOrders,
    private val scope: CoroutineScope,
    /** 选完马上离开页面也要存上，见 [remember]。 */
    private val applicationScope: CoroutineScope,
) {
    /** 这部剧（或这部电影）记下的音轨和字幕，可播放的条目默认照着选。 */
    private var trackPreference: TrackPreference? = null

    /** 设置里的首选语言和字幕关键词，没有为这部剧选过时照着选。 */
    private var settings = PlaybackSettings()

    /** 从手机传来的字幕里上次用的那条的序号；用的是片子自己的字幕时为 null。 */
    private var localSubtitleIndex: Int? = null

    /** 正在存这一页选的音轨和字幕。 */
    private var saving: Job? = null

    /** 为这部剧记下的版本，没选过时为 null。[savingVersion] 存好以后才是准的。 */
    @Volatile
    private var rememberedVersion: VersionTraits? = null

    /** 正在存这一页选的版本。 */
    private var savingVersion: Job? = null

    /** 用户在这一页自己选过版本。 */
    private var versionPicked = false

    /** 显示刚读到的 [detail]，版本、音轨和字幕都自动选。 */
    suspend fun show(session: Session, detail: ItemDetail) {
        val (shown, localIndex) = detail.withLocalSubtitles(session)
        localSubtitleIndex = localIndex
        rememberedVersion = playbackMemory.version(session, detail.item.trackPreferenceGroup)
        val version = versionChooser.choose(session, detail)
        trackPreference = playbackMemory.trackPreference(session, detail.item.trackPreferenceGroup)
        settings = playbackSettings.settings.first()
        val audioIndex = version?.let(automaticTracks()::audio)
        page.state.value = DetailUiState.Playable(
            detail = shown,
            versionIndex = detail.versions.indexOf(version).coerceAtLeast(0),
            audioIndex = audioIndex,
            subtitleIndex = automaticSubtitle(version, audioIndex),
            trackOrder = trackOrders.of(settings.languages),
        )
    }

    /** 网速量好后重新挑一次版本：不够播 4K 时换成能直接播放的 1080p。用户已经自己选了就不动。 */
    fun chooseVersionAfter(measuring: Job, session: Session, detail: ItemDetail) {
        if (detail.versions.size <= 1) return
        scope.launch {
            measuring.join()
            val chosen = versionChooser.choose(session, detail)
            if (!versionPicked) {
                page.updatePlayable { if (it.version?.id == chosen?.id) it else it.withVersion(it.detail, chosen) }
            }
        }
    }

    /** 换版本时音轨和字幕重新按偏好选，不同版本的轨道序号对不上。选的版本按剧记下。 */
    fun selectVersion(index: Int) {
        val detail = page.playable?.detail ?: return
        val version = detail.versions.getOrNull(index) ?: return
        versionPicked = true
        page.updatePlayable { it.withVersion(it.detail, version) }
        val before = savingVersion
        savingVersion = applicationScope.launch {
            // 连着换两次时按先后存
            before?.join()
            val session = page.session() ?: return@launch
            rememberedVersion = versionChooser.remember(session, detail, version)
        }
    }

    /** 选的音轨按剧记下，以后播放这部剧的其他集也照着选。 */
    fun selectAudio(index: Int) {
        val state = page.playable ?: return
        page.updatePlayable { it.withAudio(index) }
        val track = state.version?.audioTracks?.firstOrNull { it.index == index } ?: return
        val traits = track.traits()
        trackPreference = (trackPreference ?: TrackPreference()).withAudio(traits)
        remember(state) { session, group -> playbackMemory.rememberAudio(session, group, traits) }
    }

    /** [index] 为 null 表示关闭字幕。选的字幕按剧记下。 */
    fun selectSubtitle(index: Int?) {
        val state = page.playable ?: return
        page.updatePlayable { it.copy(subtitleIndex = index) }
        // 从手机传来的字幕只有这一集有，按集记，不改变这部剧其他集用的字幕
        localSubtitleIndex = index?.takeIf(LocalSubtitles::isLocal)
        val localId = localSubtitleIndex?.let(LocalSubtitles::idOf)
        applicationScope.launch {
            val session = page.session() ?: return@launch
            localSubtitles.select(SubtitleItem(session.server.id, state.detail.item.id), localId)
        }
        if (localId != null) return
        fun traits(index: Int?) = state.version?.subtitleTracks?.firstOrNull { it.index == index }?.traits()
        val picked = if (index == null) null else traits(index) ?: return
        // 关掉时也记下原来是哪条，播放时按一个键好恢复
        val before = traits(state.subtitleIndex?.takeUnless(LocalSubtitles::isLocal))
        val change = { preference: TrackPreference ->
            if (picked == null) preference.withSubtitlesOff(true, before) else preference.withSubtitle(picked)
        }
        trackPreference = change(trackPreference ?: TrackPreference())
        remember(state) { session, group -> playbackMemory.rememberTracks(session, group, change) }
    }

    /** 在应用级作用域里存，选完马上离开页面也能存上。 */
    private fun remember(state: DetailUiState.Playable, save: suspend (Session, String) -> Unit) {
        val group = state.detail.item.trackPreferenceGroup
        saving = applicationScope.launch {
            val session = page.session() ?: return@launch
            save(session, group)
        }
    }

    /**
     * 刚才播放时换了音轨或字幕、传了或者删了字幕，或者在上面一页改了、清除了为这部剧记住的版本：
     * 照新的重新选，不然再播放时又变回原来的。没换过的不动。
     * [fresh] 是从服务器新读到的详情，为 null 时还是现在的。
     */
    suspend fun reselect(session: Session, fresh: ItemDetail? = null) {
        val latest = fresh ?: page.playable?.detail ?: return
        val item = latest.item
        val local = localSubtitles.load(SubtitleItem(session.server.id, item.id))
        saving?.join()
        val preference = playbackMemory.trackPreference(session, item.trackPreferenceGroup)
        val changed = preference != trackPreference || local.selected?.trackIndex != localSubtitleIndex
        trackPreference = preference
        localSubtitleIndex = local.selected?.trackIndex
        savingVersion?.join()
        val version = playbackMemory.version(session, item.trackPreferenceGroup)
        val versionChanged = version != rememberedVersion
        rememberedVersion = version
        val chosen = if (fresh != null || versionChanged) versionChooser.choose(session, latest) else null
        page.updatePlayable { state ->
            val detail = (fresh ?: state.detail).withLocalSubtitles(local.files)
            val updated = state.withDetail(detail, chosen)
            val other = chosen?.takeIf { versionChanged && it.id != updated.version?.id }
            when {
                other != null -> state.withVersion(detail, other)
                changed -> updated.withVersion(detail, updated.version)
                else -> updated
            }
        }
    }

    /** “记住的选择”里清除了几样：版本、音轨和字幕都重新自动选。 */
    suspend fun chooseAgain(session: Session) {
        val detail = page.playable?.detail ?: return
        saving?.join()
        savingVersion?.join()
        versionPicked = false
        rememberedVersion = playbackMemory.version(session, detail.item.trackPreferenceGroup)
        trackPreference = playbackMemory.trackPreference(session, detail.item.trackPreferenceGroup)
        val version = versionChooser.choose(session, detail)
        page.updatePlayable { it.withVersion(it.detail, version) }
    }

    /** 各个版本里加上从手机传来的字幕，以及上次用的那条的序号。 */
    private suspend fun ItemDetail.withLocalSubtitles(session: Session): Pair<ItemDetail, Int?> {
        val local = localSubtitles.load(SubtitleItem(session.server.id, item.id))
        return withLocalSubtitles(local.files) to local.selected?.trackIndex
    }

    private fun ItemDetail.withLocalSubtitles(files: List<LocalSubtitle>): ItemDetail =
        copy(versions = versions.map { it.withLocalSubtitles(files) })

    /** 换成新读到的详情；原来选的版本还在就保留音轨和字幕的选择，不在了就换成 [chosen]。 */
    private fun DetailUiState.Playable.withDetail(detail: ItemDetail, chosen: MediaVersion?): DetailUiState.Playable {
        val index = detail.versions.indexOfFirst { it.id == version?.id }
        return if (index >= 0) copy(detail = detail, versionIndex = index) else withVersion(detail, chosen)
    }

    /** 换成 [detail] 里的 [version]，音轨和字幕也跟着重新选。 */
    private fun DetailUiState.Playable.withVersion(detail: ItemDetail, version: MediaVersion?): DetailUiState.Playable {
        val audioIndex = version?.let(automaticTracks()::audio)
        return copy(
            detail = detail,
            versionIndex = detail.versions.indexOfFirst { it.id == version?.id }.coerceAtLeast(0),
            audioIndex = audioIndex,
            subtitleIndex = automaticSubtitle(version, audioIndex),
        )
    }

    /** 换成 [index] 这条音轨。字幕是自动选的就按新的音轨重新选，设置了听得懂的语言时可能要开关；自己选的不动。 */
    private fun DetailUiState.Playable.withAudio(index: Int): DetailUiState.Playable {
        val automatic = subtitleIndex == automaticSubtitle(version, audioIndex)
        return copy(
            audioIndex = index,
            subtitleIndex = if (automatic) automaticSubtitle(version, index) else subtitleIndex,
        )
    }

    private fun automaticTracks() = AutomaticTracks(listOfNotNull(trackPreference), settings, localSubtitleIndex)

    /** 播 [audioIndex] 时自动选的字幕。 */
    private fun automaticSubtitle(version: MediaVersion?, audioIndex: Int?): Int? =
        version?.let { automaticTracks().subtitle(it, audioIndex) }
}
