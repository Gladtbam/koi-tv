package io.github.gladtbam.koi.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FileNameTest {
    @Test
    fun `从服务器给的路径里取文件名`() {
        assertEquals("第1集.chi.ass", fileNameIn("/media/剧/第1集.chi.ass"))
        assertEquals("第1集.chi.ass", fileNameIn("""\\nas\剧\第1集.chi.ass"""))
        assertEquals("a.srt", fileNameIn("a.srt"))
        assertNull(fileNameIn("/media/"))
        assertNull(fileNameIn(null))
    }
}
