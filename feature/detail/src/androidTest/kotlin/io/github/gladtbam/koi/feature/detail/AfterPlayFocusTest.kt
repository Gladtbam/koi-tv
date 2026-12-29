package io.github.gladtbam.koi.feature.detail

import android.view.KeyEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import io.github.gladtbam.koi.core.model.MediaItem
import io.github.gladtbam.koi.core.model.MediaType
import io.github.gladtbam.koi.core.ui.RestoreFocusEffect
import io.github.gladtbam.koi.core.ui.focusMemoryContainer
import io.github.gladtbam.koi.core.ui.rememberFocusMemory
import io.github.gladtbam.koi.core.uitest.KoiScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** “接着看什么”刚打开时焦点在哪。 */
class AfterPlayFocusTest {

    @get:Rule
    val screen = KoiScreen()

    private val opened = mutableListOf<String>()

    private fun movie(number: Int, played: Boolean = false) =
        MediaItem(id = "m$number", type = MediaType.MOVIE, name = "第 $number 部", played = played)

    /** 合集一共 12 部，看过前 [watched] 部。 */
    private fun show(watched: Int, collection: Boolean = true) {
        val films = (1..12).map { movie(it, played = it <= watched) }
        val row = CollectionRow(MediaItem(id = "c", type = MediaType.OTHER, name = "某系列"), films)
        val state = AfterPlayUiState.Loaded(
            collections = if (collection) listOf(row) else emptyList(),
            similar = listOf(movie(21), movie(22)),
        )
        screen.show {
            val memory = rememberFocusMemory()
            Box(Modifier.focusMemoryContainer(memory)) {
                RestoreFocusEffect(memory, "m1")
                AfterPlayContent("第 $watched 部", state, memory) { opened += it }
            }
        }
    }

    @Test
    fun 合集里看过很多部时_焦点也在接着该看的那一部上() {
        show(watched = 9)
        screen.assertFocused("第 10 部")
        screen.press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf("m10"), opened)
        screen.press(KeyEvent.KEYCODE_DPAD_LEFT)
        screen.assertFocused("第 9 部")
    }

    @Test
    fun 都看过了就放在第一部上() {
        show(watched = 12)
        screen.assertFocused("第 1 部")
    }

    @Test
    fun 没有合集时焦点在相似的第一部上() {
        show(watched = 0, collection = false)
        screen.assertFocused("第 21 部")
    }
}
