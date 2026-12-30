package io.github.gladtbam.koi.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TimeLeftTest {

    private fun left(runTime: Long?, position: Long?) = MediaItem(
        id = "1",
        type = MediaType.EPISODE,
        name = "第一集",
        runTimeMillis = runTime,
        resumePositionMillis = position,
    ).timeLeftMillis

    @Test
    fun `片长减去看到的位置`() = assertEquals(25L, left(runTime = 40, position = 15))

    @Test
    fun `没开始看、不知道片长、位置超出片长时没有`() {
        assertNull(left(runTime = 40, position = null))
        assertNull(left(runTime = null, position = 15))
        assertNull(left(runTime = 40, position = 45))
    }
}
