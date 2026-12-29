package io.github.gladtbam.koi.core.data.fonts

import io.github.gladtbam.koi.core.data.MirroredRequests
import io.github.gladtbam.koi.core.fonts.FontPack
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FontPacksTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val content = ByteArray(300_000) { (it % 251).toByte() }
    private val sha256 = MessageDigest.getInstance("SHA-256").digest(content).joinToString("") { "%02x".format(it) }
    private val dir get() = File(folder.root, "font-packs")

    private fun packs(
        scope: CoroutineScope,
        open: (String) -> InputStream = { ByteArrayInputStream(content) },
        free: Long = Long.MAX_VALUE,
        sha: String = sha256,
        mirror: String? = null,
    ) = FontPacks(
        dir = dir,
        scope = scope,
        io = EmptyCoroutineContext,
        open = open,
        requests = MirroredRequests({ mirror }, { _, _ -> }),
        allocatableBytes = { free },
        log = { _, _ -> },
        file = { PackFile(it.fileName, "https://example.invalid/${it.fileName}", content.size.toLong(), sha) },
    )

    private fun TestScope.state(packs: FontPacks, pack: FontPack = FontPack.SERIF): FontPackState {
        advanceUntilIdle()
        return packs.states.value.getValue(pack)
    }

    private fun stagingFiles() = File(folder.root, ".staging").listFiles().orEmpty().toList()

    @Test
    fun `下载核对通过后放进字体包文件夹`() = runTest {
        val packs = packs(this)
        assertEquals(FontPackState.Missing, packs.states.value.getValue(FontPack.SERIF))
        packs.download(FontPack.SERIF)
        assertEquals(FontPackState.Installed, state(packs))
        assertTrue(File(dir, FontPack.SERIF.fileName).readBytes().contentEquals(content))
        assertEquals(emptyList<File>(), stagingFiles())
        // 另一个包不受影响
        assertEquals(FontPackState.Missing, packs.states.value.getValue(FontPack.SANS_BOLD))
    }

    @Test
    fun `核对不上时不放进去`() = runTest {
        val packs = packs(this, sha = "0".repeat(64))
        packs.download(FontPack.SERIF)
        assertEquals(FontPackState.Failed(FontPackError.CHECKSUM), state(packs))
        assertFalse(File(dir, FontPack.SERIF.fileName).exists())
        assertEquals(emptyList<File>(), stagingFiles())
    }

    @Test
    fun `比固定的版本大时提前停下`() = runTest {
        val packs = packs(this, open = { ByteArrayInputStream(content + content) })
        packs.download(FontPack.SERIF)
        assertEquals(FontPackState.Failed(FontPackError.CHECKSUM), state(packs))
        assertFalse(File(dir, FontPack.SERIF.fileName).exists())
    }

    @Test
    fun `连不上时可以重试`() = runTest {
        var fail = true
        val packs = packs(this, open = { if (fail) throw IOException("HTTP 503") else ByteArrayInputStream(content) })
        packs.download(FontPack.SERIF)
        assertEquals(FontPackState.Failed(FontPackError.NETWORK), state(packs))
        fail = false
        packs.download(FontPack.SERIF)
        assertEquals(FontPackState.Installed, state(packs))
    }

    @Test
    fun `空间不够时不下载`() = runTest {
        var opened = false
        val packs =
            packs(
                this,
                open = {
                    opened = true
                    ByteArrayInputStream(content)
                },
                free = content.size + FontPacks.RESERVE_BYTES - 1,
            )
        packs.download(FontPack.SERIF)
        assertEquals(FontPackState.Failed(FontPackError.NO_SPACE), state(packs))
        assertFalse(opened)
    }

    @Test
    fun `取消后不留下载了一半的文件`() = runTest {
        lateinit var packs: FontPacks
        val stream = object : InputStream() {
            private var reads = 0
            override fun read(): Int = throw UnsupportedOperationException()
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (++reads == 2) packs.cancel(FontPack.SERIF)
                b.fill(1, off, off + len)
                return len
            }
        }
        packs = packs(this, open = { stream })
        packs.download(FontPack.SERIF)
        assertEquals(FontPackState.Missing, state(packs))
        assertFalse(File(dir, FontPack.SERIF.fileName).exists())
        assertEquals(emptyList<File>(), stagingFiles())
    }

    @Test
    fun `还没开始就取消也回到原来的状态`() = runTest {
        val packs = packs(this)
        packs.download(FontPack.SERIF)
        packs.cancel(FontPack.SERIF)
        assertEquals(FontPackState.Missing, state(packs))
    }

    @Test
    fun `重新打开时认出已经下载的，删掉后变回没下载`() = runTest {
        packs(this).apply { download(FontPack.SERIF) }.also { assertEquals(FontPackState.Installed, state(it)) }
        val reopened = packs(this)
        assertEquals(FontPackState.Installed, reopened.states.value.getValue(FontPack.SERIF))
        reopened.delete(FontPack.SERIF)
        assertEquals(FontPackState.Missing, state(reopened))
        assertFalse(File(dir, FontPack.SERIF.fileName).exists())
    }

    @Test
    fun `全部清除时以前的版本留下的文件也删掉`() = runTest {
        val packs = packs(this).apply { download(FontPack.SERIF) }
        assertEquals(FontPackState.Installed, state(packs))
        File(dir, "old-version.otf").writeBytes(content)
        packs.clear()
        assertEquals(FontPackState.Missing, state(packs))
        assertEquals(0, dir.list()!!.size)
    }

    @Test
    fun `连不上时经过镜像下载`() = runTest {
        val requested = mutableListOf<String>()
        val packs = packs(
            this,
            open = {
                requested += it
                if (it.startsWith("https://example.invalid/")) throw IOException("连不上")
                ByteArrayInputStream(content)
            },
            mirror = "https://gh.example.com",
        )
        packs.download(FontPack.SERIF)
        assertEquals(FontPackState.Installed, state(packs))
        val direct = "https://example.invalid/${FontPack.SERIF.fileName}"
        assertEquals(listOf(direct, "https://gh.example.com/$direct"), requested)
    }
}
