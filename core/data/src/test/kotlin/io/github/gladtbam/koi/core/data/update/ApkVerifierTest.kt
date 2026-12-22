package io.github.gladtbam.koi.core.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
        assertEquals(UpdateError.SIGNATURE, ApkVerifier.signatureError(current = setOf("a", "b"), accepted = setOf("a")))
    }

    @Test
    fun `读不到证书时交给系统核对，不说签名不同`() {
        assertNull(ApkVerifier.signatureError(current = setOf("a"), accepted = emptySet()))
        assertNull(ApkVerifier.signatureError(current = emptySet(), accepted = setOf("a")))
    }
}
