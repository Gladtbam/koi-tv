package io.github.gladtbam.koi.core.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.gladtbam.koi.core.model.AudioTrack
import io.github.gladtbam.koi.core.model.SubtitleTrack
import javax.inject.Inject

/**
 * 音轨和字幕的列表怎么排：首选语言和界面语言的排在最前面，其余照文件里的顺序。
 * 有的影片有几十条字幕，要用的那条常常在很后面。只影响列表，不影响自动选哪一条。
 */
data class TrackOrder(private val preference: LanguagePreference, private val interfaceLanguage: String?) {

    private val audioLanguages: List<String> =
        (listOfNotNull(preference.audio) + preference.understood + LanguagePreference.spokenIn(interfaceLanguage))
            .distinct()

    private val subtitleLanguages: List<String> = listOfNotNull(
        preference.subtitle?.takeIf { it != LanguagePreference.SUBTITLES_OFF },
        LanguagePreference.writtenIn(interfaceLanguage),
    ).distinct()

    fun <T> audio(tracks: List<T>, track: (T) -> AudioTrack): List<T> =
        tracks.sortedBy { preference.rank(track(it), audioLanguages) }

    fun <T> subtitles(tracks: List<T>, track: (T) -> SubtitleTrack): List<T> =
        tracks.sortedBy { preference.rank(track(it), subtitleLanguages) }

    fun audio(tracks: List<AudioTrack>): List<AudioTrack> = audio(tracks) { it }

    fun subtitles(tracks: List<SubtitleTrack>): List<SubtitleTrack> = subtitles(tracks) { it }

    companion object {
        /** 照文件里的顺序。 */
        val AS_IN_FILE = TrackOrder(LanguagePreference(), interfaceLanguage = null)
    }
}

/** 按设置里的语言和 Koi 现在的界面语言（[interfaceLanguage]）定 [TrackOrder]。 */
class TrackOrders(private val interfaceLanguage: () -> String?) {
    @Inject
    constructor(@ApplicationContext context: Context) : this({ AppLanguageSetting.languageTag(context) })

    fun of(preference: LanguagePreference) = TrackOrder(preference, interfaceLanguage())
}
