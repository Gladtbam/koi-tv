package io.github.gladtbam.koi.core.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackTitlesTest {

    @Test
    fun `标题里说了语言`() {
        val titles = listOf(
            "简日双语", "简日双语（VCB-Studio）", "簡體中文",
            "繁中", "CHS", "[Nekomoe] CHS&JPN", "chs_jp", "SC", "BIG5", "Chinese (Simplified)",
            "English SDH", "Signs & Songs [ENG]", "日本語", "国语 5.1", "Español (Latinoamérica)", "Français", "German",
            "台配", "zh-Hant",
        )
        for (title in titles) assertTrue(title, titleNamesLanguage(title, "中文"))
        // 用界面语言写的语言名，表里没有也认得
        assertTrue(titleNamesLanguage("越南语字幕", "越南语"))
    }

    @Test
    fun `只写了字幕组、音频格式或用途的不算`() {
        val titles = listOf(
            "VCB-Studio", "Nekomoe kissaten", "喵萌奶茶馆", "北宇治字幕组", "樱都字幕组", "Kamigami", "Sakurato",
            "Beatrice-Raws", "FLAC 2.0", "Dolby Digital Plus 5.1", "Commentary", "Full Subtitles", "Signs & Songs",
            "Subtitle #1", "Main", "BDRip-1080p", "Forced", "特效", "官方",
        )
        for (title in titles) assertFalse(title, titleNamesLanguage(title, "简体中文"))
    }
}
