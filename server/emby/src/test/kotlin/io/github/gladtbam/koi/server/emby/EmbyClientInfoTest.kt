package io.github.gladtbam.koi.server.emby

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EmbyClientInfoTest {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `设备 ID 生成一次就一直用`() {
        val file = File(folder.root, "id")
        val id = EmbyClientInfo.deviceId(file)
        assertTrue(Regex("[0-9a-f]{32}").matches(id))
        assertEquals(id, EmbyClientInfo.deviceId(file))
    }

    @Test
    fun `存不下时先用新的，不出错`() {
        // 所在的目录不存在，和存储空间满了一样写不进去
        val file = File(folder.root, "missing/id")
        val id = EmbyClientInfo.deviceId(file)
        assertTrue(Regex("[0-9a-f]{32}").matches(id))
        assertNotEquals(id, EmbyClientInfo.deviceId(file))
    }
}
