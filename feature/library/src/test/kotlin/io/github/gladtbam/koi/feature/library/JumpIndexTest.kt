package io.github.gladtbam.koi.feature.library

import io.github.gladtbam.koi.core.model.BrowseName
import io.github.gladtbam.koi.core.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JumpIndexTest {

    private fun name(id: String, name: String, sortName: String? = null, type: MediaType = MediaType.MOVIE) =
        BrowseName(id, type, name, sortName)

    @Test
    fun `每个字母跳到第一次出现的那一项，按跳转栏的顺序排`() {
        val index = buildJumpIndex(
            listOf(
                name("b1", "Bocchi"),
                name("a1", "Akira"),
                name("b2", "Berserk"),
                name("n", "86"),
                name("c", "Clannad"),
            ),
            ::testInitial,
        )
        assertEquals(listOf('#', 'A', 'B', 'C'), index.targets.keys.toList())
        assertEquals(JumpTarget("b1", 0), index.targets['B'])
        assertEquals(JumpTarget("n", 3), index.targets['#'])
        assertEquals('B', index.letterOf("b2"))
        assertNull(index.letterOf("missing"))
        assertNull(index.letterOf(null))
    }

    @Test
    fun `有排序名时按排序名算`() {
        val index = buildJumpIndex(
            listOf(
                name("m", "The Matrix", sortName = "matrix"),
                name("s", "阿松", sortName = "a song"),
                name("x", "Xenia", sortName = " "),
            ),
            ::testInitial,
        )
        assertEquals('M', index.letterOf("m"))
        assertEquals('A', index.letterOf("s"))
        // 排序名是空白时用名称
        assertEquals('X', index.letterOf("x"))
    }

    @Test
    fun `打不开的条目不参与跳转，但占着服务器列表里的位置`() {
        val index = buildJumpIndex(
            listOf(name("song", "Ave Maria", type = MediaType.OTHER), name("movie", "Avatar")),
            ::testInitial,
        )
        assertEquals(JumpTarget("movie", 1), index.targets['A'])
        assertNull(index.letterOf("song"))
    }
}
