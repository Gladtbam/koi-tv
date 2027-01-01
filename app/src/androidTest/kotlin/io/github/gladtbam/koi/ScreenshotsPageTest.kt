package io.github.gladtbam.koi

import android.graphics.Bitmap
import android.view.KeyEvent
import androidx.test.platform.app.InstrumentationRegistry
import io.github.gladtbam.koi.core.data.AppLanguage
import io.github.gladtbam.koi.feature.settings.R as SettingsR
import io.github.gladtbam.koi.feature.settings.screenshots.ScreenshotsScreen
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 在电视上看截图：从列表放大，左右翻看，删掉，再回到列表。 */
class ScreenshotsPageTest {

    private val koi = KoiUnderTest()
    private val viewer = koi.viewer
    private val folder = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "screenshots")

    @Before
    fun 放几张截图() {
        folder.deleteRecursively()
        folder.mkdirs()
        val now = System.currentTimeMillis()
        // 排成两行，最新的是 0
        repeat(COUNT) { index ->
            val file = File(folder, "Koi-$index.jpg")
            val picture = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888)
            file.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 80, it) }
            file.setLastModified(now - index * 60_000L)
        }
    }

    @After
    fun 清掉() {
        folder.deleteRecursively()
    }

    private fun position(index: Int, count: Int) = koi.string(SettingsR.string.screenshots_position, index, count)

    @Test
    fun 放大_左右翻看_删除_回到列表时焦点在最后看的那张上() {
        koi.open(AppLanguage.SIMPLIFIED_CHINESE)
        koi.show { ScreenshotsScreen() }
        viewer.waitFor(koi.string(SettingsR.string.screenshots_note))
        viewer.waitUntil("焦点在第一张上") { viewer.focused().isNotEmpty() }
        val first = viewer.focused()

        viewer.press(KeyEvent.KEYCODE_DPAD_CENTER)
        viewer.waitForFocus(position(1, COUNT))
        // 从第一张往左绕到最后一张
        viewer.press(KeyEvent.KEYCODE_DPAD_LEFT)
        viewer.waitForFocus(position(COUNT, COUNT))

        // 焦点先在“取消”上，按错了不会删
        viewer.press(KeyEvent.KEYCODE_DPAD_CENTER)
        viewer.waitForFocus(koi.string(SettingsR.string.screenshots_delete_cancel))
        viewer.press(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER)
        viewer.waitForFocus(position(COUNT - 1, COUNT - 1))
        assertEquals((0..COUNT - 2).map { "Koi-$it.jpg" }, folder.list().orEmpty().sorted())

        viewer.press(KeyEvent.KEYCODE_BACK)
        viewer.waitFor(koi.string(SettingsR.string.screenshots_note))
        viewer.waitUntil("焦点在最后看的那张上") { viewer.focused().isNotEmpty() && first != viewer.focused() }
        // 它是第一行的最后一张，再按右绕回第一张
        viewer.press(KeyEvent.KEYCODE_DPAD_RIGHT)
        viewer.waitForFocus(first)
    }

    @Test
    fun 没有截图时说明怎么截() {
        folder.deleteRecursively()
        koi.open(AppLanguage.SIMPLIFIED_CHINESE)
        koi.show { ScreenshotsScreen() }
        viewer.waitFor(koi.string(SettingsR.string.screenshots_none))
        assertTrue(viewer.cutOff().isEmpty())
    }

    private companion object {
        /** 一行 4 张，删掉一张后正好一行。 */
        const val COUNT = 5
    }
}
