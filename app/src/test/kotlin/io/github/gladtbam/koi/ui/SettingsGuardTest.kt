package io.github.gladtbam.koi.ui

import androidx.navigation3.runtime.NavKey
import io.github.gladtbam.koi.feature.settings.SettingsDestination
import io.github.gladtbam.koi.navigation.AccountChooserKey
import io.github.gladtbam.koi.navigation.HomeKey
import io.github.gladtbam.koi.navigation.LoginHeadersKey
import io.github.gladtbam.koi.navigation.ServerSelectKey
import io.github.gladtbam.koi.navigation.SettingsKey
import io.github.gladtbam.koi.navigation.SettingsPageKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SettingsGuardTest {

    private val home = HomeKey("koi")

    @Test
    fun `没上锁时直接打开，上了锁先问`() = runTest {
        val locked = MutableStateFlow<Boolean?>(false)
        val guard = SettingsGuard(locked, backgroundScope)
        var opened = 0
        guard.open { opened++ }
        assertEquals(1, opened)
        assertNull(guard.asking)

        locked.value = true
        guard.open { opened++ }
        assertEquals(1, opened)
        assertNotNull(guard.asking)
        guard.dismiss()
        assertNull(guard.asking)
    }

    @Test
    fun `刚启动还不知道有没有锁时等一下`() = runTest {
        val locked = MutableStateFlow<Boolean?>(null)
        val guard = SettingsGuard(locked, backgroundScope)
        var opened = false
        guard.open { opened = true }
        runCurrent()
        assertNull(guard.asking)

        locked.value = true
        runCurrent()
        assertNotNull(guard.asking)
        assertEquals(false, opened)
    }

    @Test
    fun `锁上时从设置和添加账号的页面退出来，别的页面留着`() {
        fun left(vararg keys: NavKey) = keys.toMutableList().apply { leaveLocked() }
        assertEquals(listOf(home), left(home, SettingsKey, SettingsPageKey(SettingsDestination.FONTS)))
        assertEquals(listOf<NavKey>(AccountChooserKey), left(AccountChooserKey, ServerSelectKey, LoginHeadersKey))
        assertEquals(listOf(home), left(home))
    }

    @Test
    fun `一个账号也没有时，登录不受锁影响`() {
        val login = mutableListOf<NavKey>(ServerSelectKey, LoginHeadersKey)
        assertEquals(-1, login.firstLocked())
        login.leaveLocked()
        assertEquals(listOf(ServerSelectKey, LoginHeadersKey), login)
    }
}
