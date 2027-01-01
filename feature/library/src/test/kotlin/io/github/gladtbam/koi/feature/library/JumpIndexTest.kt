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

    @Test
    fun `名称从 Z 到 A 排时，字母也从 Z 开始`() {
        val names = listOf("Zoo", "Bee", "Bat", "Ant", "1984").mapIndexed { index, name ->
            BrowseName("$index", MediaType.MOVIE, name, sortName = null)
        }
        val index = buildJumpIndex(names, ::testInitial, reversed = true)
        assertEquals(listOf('Z', 'B', 'A', '#'), index.targets.keys.toList())
        assertEquals(JumpTarget("1", 1), index.targets['B'])
        assertEquals(JumpTarget("0", 0), index.first)
    }

    @Test
    fun `文件夹排在前面时，字母跳到多的那一半，只有文件夹里有的也跳得到`() {
        val names = listOf(
            name("fa", "Abc", type = MediaType.FOLDER),
            name("fc", "Cde", type = MediaType.FOLDER),
            name("a", "Akira"),
            name("b", "Berserk"),
            name("z", "Zoo"),
        )
        val index = buildJumpIndex(names, ::testInitial, foldersFirst = true)
        assertEquals(JumpTarget("a", 2), index.targets['A'])
        assertEquals(JumpTarget("fc", 1), index.targets['C'])
        assertEquals('A', index.letterOf("fa"))
        assertEquals(JumpTarget("fa", 0), index.first)

        // 大多是文件夹时反过来
        val folders = buildJumpIndex(names.take(3), ::testInitial, foldersFirst = true)
        assertEquals(JumpTarget("fa", 0), folders.targets['A'])
    }
}
