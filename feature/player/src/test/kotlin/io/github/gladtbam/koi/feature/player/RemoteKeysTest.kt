package io.github.gladtbam.koi.feature.player

import androidx.media3.common.C
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RemoteKeysTest {

    @Test
    fun `数字几跳到片长的几成，0 回到开头`() {
        assertEquals(0L, RemoteKeys.seekTarget(1_440_000, 0))
        assertEquals(720_000L, RemoteKeys.seekTarget(1_440_000, 5))
        assertEquals(1_296_000L, RemoteKeys.seekTarget(1_440_000, 9))
    }

    @Test
    fun `片长还不知道时不跳`() {
        assertNull(RemoteKeys.seekTarget(C.TIME_UNSET, 5))
        assertNull(RemoteKeys.seekTarget(0, 5))
    }
}
