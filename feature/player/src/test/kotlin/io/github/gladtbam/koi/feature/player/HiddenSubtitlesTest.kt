package io.github.gladtbam.koi.feature.player

import io.github.gladtbam.koi.core.data.TrackPreference
import io.github.gladtbam.koi.core.data.traits
import io.github.gladtbam.koi.feature.player.cast.CastUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HiddenSubtitlesTest {
    private val hidden = HiddenSubtitles()

    private fun option(index: Int, language: String, title: String? = null, available: Boolean = true) =
        SubtitleOption(subtitleTrack(index, language).copy(title = title), available)

    private val bilingual = option(7, "chi", "简日双语")
    private val traditional = option(3, "chi", "繁体")
    private val english = option(4, "eng")
    private val options = listOf(bilingual, traditional, english)
    private val next = listOf(option(2, "eng"), option(5, "chi", "简日双语"), option(6, "chi", "繁体"))

    @Test
    fun `恢复刚才关掉的，第二条也一起`() {
        hidden.hide(traditional.track, english.track)
        assertEquals(listOf(3, 4), hidden.restored(options))
        // 恢复以后只剩一条了，再关再开也只有一条
        hidden.hide(traditional.track)
        assertEquals(listOf(3), hidden.restored(options))
    }

    @Test
    fun `换了一集，轨道的序号和顺序不同时找最像的`() {
        hidden.hide(traditional.track, english.track)
        assertEquals(listOf(6, 2), hidden.restored(next))
    }

    @Test
    fun `没关掉过、这一集里没有时，是能用的第一条`() {
        val broken = listOf(option(1, "jpn", available = false)) + options
        assertEquals(listOf(7), hidden.restored(broken))
        hidden.hide(option(9, "fre").track)
        assertEquals(listOf(7), hidden.restored(broken))
        assertEquals(emptyList<Int>(), hidden.restored(emptyList()))
    }

    @Test
    fun `重新播放时照着为这部剧记下的恢复，换了别的剧不用前一部的`() {
        val preference = TrackPreference(
            subtitle = traditional.track.traits(),
            secondarySubtitle = english.track.traits(),
            subtitlesOff = true,
        )
        hidden.begin("剧", preference)
        assertEquals(listOf(6, 2), hidden.restored(next))
        // 在面板里换过以后记下的也变了，不用以前关掉的
        hidden.hide(traditional.track, english.track)
        hidden.begin("剧", TrackPreference(subtitle = bilingual.track.traits()))
        assertEquals(listOf(5), hidden.restored(next))

        hidden.begin("另一部剧", remembered = null)
        assertEquals(listOf(2), hidden.restored(next))
    }

    @Test
    fun `手机点播时要求不显示字幕，按键显示这部剧原来用的`() {
        hidden.begin("剧", TrackPreference(subtitle = english.track.traits()))
        assertEquals(listOf(2), hidden.restored(next.reversed()))
    }

    @Test
    fun `记下的一样时还认得是同一个文件里的哪条`() {
        // 语言、标题都一样，只有序号不同
        val twins = listOf(option(3, "chi"), option(4, "chi"))
        hidden.hide(twins[1].track)
        hidden.begin("剧", TrackPreference(subtitle = twins[1].track.traits(), subtitlesOff = true))
        assertEquals(listOf(3), hidden.restored(twins))
        hidden.hide(twins[1].track)
        hidden.begin("剧", TrackPreference(subtitle = twins[1].track.traits(), subtitlesOff = true))
        assertEquals(listOf(4), hidden.restored(twins))
    }

    @Test
    fun `投屏只有一条，按一下关掉，再按是刚才的`() {
        assertNull(hidden.next(CastUiState(subtitleOptions = options, selectedSubtitle = 3)))
        hidden.hide(traditional.track)
        assertEquals(3, hidden.next(CastUiState(subtitleOptions = options)))
        assertNull(HiddenSubtitles().next(CastUiState()))
    }

    @Test
    fun `从手机传来的只在有它的那一集恢复，其他集用为这部剧记下的`() {
        val sent = option(-101, "chi").let { it.copy(track = it.track.copy(language = null, title = "手机传来的")) }
        hidden.begin("剧", TrackPreference(subtitle = english.track.traits()))
        hidden.hide(sent.track, traditional.track)
        assertEquals(listOf(-101, 3), hidden.restored(options + sent))

        // 下一集没有它
        hidden.begin("剧", TrackPreference(subtitle = english.track.traits(), subtitlesOff = true))
        assertEquals(listOf(2), hidden.restored(next))
        // 又关掉了片子自己的，恢复的就是它
        hidden.hide(bilingual.track)
        assertEquals(listOf(7), hidden.restored(options + sent))
    }
}
