package io.github.gladtbam.koi.feature.settings.fonts

import io.github.gladtbam.koi.core.data.fonts.LocalFont
import io.github.gladtbam.koi.core.fonts.FontFace
import io.github.gladtbam.koi.core.fonts.SubstituteRules
import io.github.gladtbam.koi.core.fonts.SubtitleFontStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SubstituteChoicesTest {

    private val imported = listOf(
        LocalFont("a.ttf", 1, listOf(FontFace("Zen Maru Gothic", "Regular"), FontFace("Zen Maru Gothic", "Bold"))),
        LocalFont("b.ttc", 1, listOf(FontFace("霞鹜文楷", null), FontFace("noto sans cjk", null))),
    )

    @Test
    fun `可选的是内置黑体、有的话宋体、导入的字体，按字体名去重`() {
        assertEquals(
            listOf(SubstituteRules.NOTO_SANS_CJK, SubstituteRules.NOTO_SERIF_CJK, "Zen Maru Gothic", "霞鹜文楷"),
            substituteChoices(serifAvailable = true, imported = imported),
        )
        assertEquals(
            listOf(SubstituteRules.NOTO_SANS_CJK),
            substituteChoices(serifAvailable = false, imported = emptyList()),
        )
    }

    @Test
    fun `没选时按默认：楷体跟宋体，宋体没有时用黑体，圆体跟黑体`() {
        val none = SubstituteRules()
        assertEquals(
            SubstituteRules.NOTO_SERIF_CJK,
            resolvedSubstitute(none, SubtitleFontStyle.KAI, serifAvailable = true),
        )
        assertEquals(
            SubstituteRules.NOTO_SANS_CJK,
            resolvedSubstitute(none, SubtitleFontStyle.SERIF, serifAvailable = false),
        )
        assertEquals(
            SubstituteRules.NOTO_SANS_CJK,
            resolvedSubstitute(none, SubtitleFontStyle.ROUNDED, serifAvailable = true),
        )
        assertNull(resolvedSubstitute(none, SubtitleFontStyle.MONOSPACE, serifAvailable = true))

        val chosen =
            SubstituteRules(
                styles = mapOf(SubtitleFontStyle.SERIF to "霞鹜文楷", SubtitleFontStyle.SANS to "Zen Maru Gothic"),
            )
        assertEquals("霞鹜文楷", resolvedSubstitute(chosen, SubtitleFontStyle.KAI, serifAvailable = false))
        assertEquals("Zen Maru Gothic", resolvedSubstitute(chosen, SubtitleFontStyle.ROUNDED, serifAvailable = false))
    }
}
