package io.github.gladtbam.koi.core.data

import java.io.ByteArrayInputStream
import java.security.MessageDigest
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VerifiedDownloadTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val bytes = ByteArray(300_000) { (it % 251).toByte() }
    private val sha256 = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Test
    fun `大小和 SHA-256 都对时存好，并报告进度`() = runTest {
        val target = folder.newFile()
        val progress = mutableListOf<Long>()
        val check =
            downloadVerified(
                ByteArrayInputStream(bytes),
                target,
                bytes.size.toLong(),
                sha256,
                progressStepBytes = 100_000,
            ) {
                progress += it
            }
        assertEquals(DownloadCheck.OK, check)
        assertTrue(target.readBytes().contentEquals(bytes))
        assertTrue(progress.isNotEmpty() && progress.all { it <= bytes.size })
    }

    @Test
    fun `比说好的大、小或者内容不对都算对不上`() = runTest {
        val target = folder.newFile()
        assertEquals(
            DownloadCheck.MISMATCH,
            downloadVerified(ByteArrayInputStream(bytes), target, bytes.size - 1L, sha256),
        )
        assertEquals(
            DownloadCheck.MISMATCH,
            downloadVerified(ByteArrayInputStream(bytes), target, bytes.size + 1L, sha256),
        )
        val other = bytes.copyOf().also { it[0] = 7 }
        assertEquals(
            DownloadCheck.MISMATCH,
            downloadVerified(ByteArrayInputStream(other), target, bytes.size.toLong(), sha256),
        )
    }

    @Test
    fun `写不进文件时不算网络错误`() = runTest {
        // 目标是个文件夹，打不开来写
        val target = folder.newFolder()
        assertEquals(
            DownloadCheck.WRITE_FAILED,
            downloadVerified(ByteArrayInputStream(bytes), target, bytes.size.toLong(), sha256),
        )
    }
}
