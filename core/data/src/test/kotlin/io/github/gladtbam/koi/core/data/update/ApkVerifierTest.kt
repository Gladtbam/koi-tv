package io.github.gladtbam.koi.core.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ApkVerifierTest {

    @Test
    fun `签名相同或者轮换过的可以更新`() {
        assertNull(ApkVerifier.signatureError(current = setOf("a"), accepted = setOf("a")))
        // 换了证书，安装包里带着旧证书的证明
        assertNull(ApkVerifier.signatureError(current = setOf("a"), accepted = setOf("b", "a")))
    }

    @Test
    fun `签名不同的不能更新`() {
        assertEquals(UpdateError.SIGNATURE, ApkVerifier.signatureError(current = setOf("a"), accepted = setOf("b")))
        assertEquals(
            UpdateError.SIGNATURE,
            ApkVerifier.signatureError(current = setOf("a", "b"), accepted = setOf("a")),
        )
    }

    @Test
    fun `读不到证书时交给系统核对，不说签名不同`() {
        assertNull(ApkVerifier.signatureError(current = setOf("a"), accepted = emptySet()))
        assertNull(ApkVerifier.signatureError(current = emptySet(), accepted = setOf("a")))
    }

    private val installed =
        ApkStamp(versionCode = 230_002, versionName = "0.23.0", edition = "standard", commitTime = 2_000)

    @Test
    fun `更高的版本，或者同一版本里不更旧的提交可以装`() {
        assertTrue(
            isExpectedApk(
                installed,
                installed.copy(versionCode = 240_002, versionName = "0.24.0", commitTime = 1_000),
                "0.24.0",
            ),
        )
        assertTrue(isExpectedApk(installed, installed.copy(commitTime = 3_000), "0.23.0"))
        // 清单里还没写提交时间的旧版本
        val old = installed.copy(versionCode = 220_002, versionName = "0.22.0", edition = null, commitTime = null)
        assertTrue(isExpectedApk(old, installed, "0.23.0"))
    }

    @Test
    fun `拿以前发布的、另一种或者别的版本冒充时不装`() {
        assertFalse(isExpectedApk(installed, installed.copy(commitTime = 1_000), "0.23.0"))
        assertFalse(isExpectedApk(installed, installed.copy(commitTime = null), "0.23.0"))
        assertFalse(isExpectedApk(installed, installed, "0.23.1"))
        assertFalse(isExpectedApk(installed, installed.copy(versionCode = 220_002, versionName = "0.22.0"), "0.22.0"))
        assertFalse(
            isExpectedApk(
                installed.copy(edition = "no-telemetry"),
                installed.copy(versionCode = 240_002, versionName = "0.24.0"),
                "0.24.0",
            ),
        )
    }
}
