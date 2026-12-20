package io.github.gladtbam.koi.core.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppVersionTest {

    @Test
    fun `versionCode 的个位区分安装包`() {
        assertEquals(ApkVariant.UNIVERSAL, apkVariantOf(8000))
        assertEquals(ApkVariant.ARM32, apkVariantOf(8001))
        assertEquals(ApkVariant.ARM64, apkVariantOf(8002))
        assertEquals(ApkVariant.ARM64, apkVariantOf(100_012))
        assertNull(apkVariantOf(8003))
    }

    @Test
    fun `提交号截成 7 位`() {
        assertEquals("dd3fc36", shortCommit("dd3fc3692e1c3f0b6f0a3c8b2a1d9e8f7c6b5a40"))
        assertEquals("dd3fc36", shortCommit(" DD3FC3692E1C3F0B6F0A3C8B2A1D9E8F7C6B5A40 "))
        assertEquals("1234567", shortCommit("1234567890123456789012345678901234567890"))
    }

    @Test
    fun `不是提交号时不显示`() {
        assertNull(shortCommit(null))
        assertNull(shortCommit(""))
        assertNull(shortCommit("main"))
        assertNull(shortCommit("abc12"))
        assertNull(shortCommit("\${koiBuildCommit}"))
    }
}
