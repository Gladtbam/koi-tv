package io.github.gladtbam.koi.feature.player

import androidx.media3.common.Player
import io.github.gladtbam.koi.core.testing.unused
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SeekingTest {
    private val stage = stage()
    private var position = 600_000L
    private val player = object : Player by unused() {
        override fun getCurrentPosition() = position

        override fun seekTo(positionMs: Long) {
            position = positionMs
        }
    }

    private class FakeGroup : GroupControl {
        override var following = false
        override val waiting = MutableStateFlow(false)
        val sought = mutableListOf<Long>()

        override fun play() = following
        override fun pause() = following
        override fun seekTo(positionMillis: Long): Boolean {
            if (following) sought += positionMillis
            return following
        }
    }

    private val group = FakeGroup()
    private var seeks = 0

    /** 整十秒上有关键帧。 */
    private fun TestScope.seeking(nearby: (Long) -> Long = { it / 10_000 * 10_000 }) =
        Seeking(stage, backgroundScope, { player }, group, nearby) { seeks++ }

    private val origin get() = stage.ready?.jumpedFrom

    @Test
    fun `跳得远才提示，快进快退不提示`() = runTest {
        val seeking = seeking()
        seeking.seekTo(660_000)
        // 按了 60 秒的后退键，真的跳之前又播过去一点
        position = 661_400
        seeking.seekTo(600_000)
        assertNull(origin)
        seeking.seekTo(665_001)
        assertEquals(JumpOrigin(600_000, offered = true), origin)
        assertEquals(3, seeks)
    }

    @Test
    fun `快进快退停在附近，别的跳转和跟着组时照原样`() = runTest {
        val seeking = seeking()
        seeking.seekNear(615_000)
        assertEquals(610_000, position)
        seeking.seekTo(625_000)
        assertEquals(625_000, position)
        seeking.jump(633_000)
        assertEquals(633_000, position)
        seeking.seekNear(-3_000)
        assertEquals(0, position)
        group.following = true
        seeking.seekNear(615_000)
        assertEquals(listOf(615_000L), group.sought)
    }

    @Test
    fun `一次快进 60 秒，停在更远一点的关键帧上也不算跳远`() = runTest {
        val seeking = seeking(nearby = { it + 9_000 })
        seeking.seekNear(660_000)
        assertEquals(669_000, position)
        assertNull(origin)
    }

    @Test
    fun `往回跳远了也提示，不会跳到开头以前`() = runTest {
        seeking().seekTo(-5_000)
        assertEquals(0, position)
        assertEquals(JumpOrigin(600_000, offered = true), origin)
    }

    @Test
    fun `连着跳了几次，回到最开始的地方`() = runTest {
        val seeking = seeking()
        seeking.seekTo(900_000)
        seeking.seekTo(1_200_000)
        seeking.seekTo(1_230_000)
        assertEquals(JumpOrigin(600_000, offered = true), origin)
        seeking.goBack()
        assertEquals(600_000, position)
    }

    @Test
    fun `自己找回了原来的地方，不再提示`() = runTest {
        val seeking = seeking()
        seeking.seekTo(900_000)
        position = 905_000
        seeking.seekTo(610_000)
        assertEquals(JumpOrigin(905_000, offered = false), origin)
        advanceTimeBy(Seeking.OFFER_MS + 1)
        seeking.goBack()
        assertEquals(905_000, position)
    }

    @Test
    fun `提示收起后再跳远，记的是这一次的`() = runTest {
        val seeking = seeking()
        seeking.seekTo(900_000)
        seeking.expire()
        assertEquals(JumpOrigin(600_000, offered = false), origin)
        seeking.seekTo(1_200_000)
        assertEquals(JumpOrigin(900_000, offered = true), origin)
    }

    @Test
    fun `回去以后不再提示，再按一次又回到刚才的地方`() = runTest {
        val seeking = seeking()
        seeking.goBack()
        assertEquals("没跳远过", 600_000, position)
        seeking.seekTo(900_000)
        position = 903_000
        seeking.goBack()
        assertEquals(600_000, position)
        assertEquals(JumpOrigin(903_000, offered = false), origin)
        seeking.goBack()
        assertEquals(903_000, position)
    }

    @Test
    fun `一直被控制栏盖着，隔久了就不提示了`() = runTest {
        val seeking = seeking()
        seeking.seekTo(900_000)
        advanceTimeBy(Seeking.OFFER_MS - 1)
        // 又跳了一次，重新算时间
        seeking.seekTo(1_200_000)
        advanceTimeBy(Seeking.OFFER_MS - 1)
        assertEquals(true, origin?.offered)
        advanceTimeBy(2)
        assertEquals(JumpOrigin(600_000, offered = false), origin)
    }

    @Test
    fun `跳过片头这些不记`() = runTest {
        seeking().jump(900_000)
        assertEquals(900_000, position)
        assertNull(origin)
        assertEquals(1, seeks)
    }

    @Test
    fun `一起看时去和回都交给组`() = runTest {
        group.following = true
        val seeking = seeking()
        seeking.seekTo(900_000)
        // 组还没发话，播放器没动，马上按键来回
        seeking.goBack()
        seeking.goBack()
        assertEquals(listOf(900_000L, 600_000L, 900_000L), group.sought)
        assertEquals("自己的播放器不动，等组来跳", 600_000, position)
        // 过一会儿以播放器的位置为准
        position = 907_000
        advanceTimeBy(Seeking.GROUP_SEEK_MS + 1)
        seeking.goBack()
        assertEquals(JumpOrigin(907_000, offered = false), origin)
    }
}
