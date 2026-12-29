package io.github.gladtbam.koi.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 每个窗口都要自己接鼠标和触摸，每个页面都要传进动画设置：漏了的话用遥控器测不出来。 */
class PointerRootTest {
    private val sources = listOf("../app", "../core", "../feature", "../player")
        .flatMap { File(it).walkTopDown().onEnter { dir -> dir.name != "build" } }
        .filter { it.extension == "kt" && "/src/main/" in it.invariantSeparatorsPath }

    @Test
    fun `弹窗都用 KoiDialog`() {
        val direct =
            sources.filter {
                "import androidx.compose.ui.window.Dialog\n" in it.readText() ||
                    "import androidx.compose.ui.window.Popup\n" in it.readText()
            }
        assertEquals(listOf("PointerInput.kt"), direct.map { it.name })
    }

    @Test
    fun `每个页面最外层都有 PointerRoot 和 ProvideInterfaceEffects`() {
        // 屏保点哪里都是退出，没有按钮
        val screensaver = setOf("KoiDreamService.kt", "ScreensaverPreviewActivity.kt")
        val pages = sources.filter { "setContent {" in it.readText() && it.name !in screensaver }
        assertTrue(pages.size >= 3)
        assertEquals(emptyList<String>(), pages.filter { "PointerRoot {" !in it.readText() }.map { it.name })
        // 界面测试的那一页不读设置
        assertEquals(
            listOf("KoiScreen.kt"),
            pages.filter { "ProvideInterfaceEffects(" !in it.readText() }.map { it.name },
        )
    }
}
