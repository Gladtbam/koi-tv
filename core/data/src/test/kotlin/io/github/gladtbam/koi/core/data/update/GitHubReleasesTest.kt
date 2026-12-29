package io.github.gladtbam.koi.core.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubReleasesTest {

    private val sha = "ab".repeat(32)
    private val commit = "1234567890abcdef1234567890abcdef12345678"

    private fun target(version: String = "0.8.0", commit: String? = null, suffix: String = "-arm64-v8a.apk") =
        UpdateTarget(
            apiBase = "https://api.example.invalid/repos/o/r",
            versionName = version,
            commit = commit,
            assetSuffix = suffix,
        )

    private fun asset(name: String, digest: String? = "sha256:$sha") =
        GitHubAsset(name = name, size = 100, url = "https://example.invalid/$name", digest = digest)

    private fun release(tag: String, vararg names: String, prerelease: Boolean = false, target: String? = null) =
        GitHubRelease(
            tagName = tag,
            targetCommitish = target,
            prerelease = prerelease,
            assets = names.map { asset(it) },
        )

    @Test
    fun `版本号是三段数字`() {
        assertEquals(listOf(0, 10, 0), parseVersion("v0.10.0"))
        assertEquals(listOf(1, 2, 3), parseVersion("1.2.3"))
        assertNull(parseVersion("1.2"))
        assertNull(parseVersion("1.2.3-beta"))
        assertNull(parseVersion("1.02.3"))
        assertNull(parseVersion("ci"))
    }

    @Test
    fun `按数字比较版本`() {
        assertTrue(isNewer("0.10.0", "0.9.0"))
        assertTrue(isNewer("1.0.0", "0.99.99"))
        assertFalse(isNewer("0.9.0", "0.9.0"))
        assertFalse(isNewer("0.8.9", "0.9.0"))
        assertFalse(isNewer("ci", "0.9.0"))
    }

    @Test
    fun `正式版选出位数和版本都对的安装包`() {
        val release = release(
            "v0.9.0",
            "koi-0.9.0-armeabi-v7a.apk",
            "koi-0.9.0-arm64-v8a.apk",
            "koi-0.9.0-no-telemetry-arm64-v8a.apk",
            "SHA256SUMS",
        )
        val standard = releaseCandidate(release, target()) as Candidate.Found
        assertEquals("koi-0.9.0-arm64-v8a.apk", standard.asset.name)
        assertEquals("0.9.0", standard.versionName)
        assertNull(standard.commit)
        val noTelemetry = releaseCandidate(release, target(suffix = "-no-telemetry-arm64-v8a.apk")) as Candidate.Found
        assertEquals("koi-0.9.0-no-telemetry-arm64-v8a.apk", noTelemetry.asset.name)
    }

    @Test
    fun `正式版不比现在新时没有更新`() {
        val release = release("v0.8.0", "koi-0.8.0-arm64-v8a.apk")
        assertEquals(Candidate.None, releaseCandidate(release, target()))
        assertEquals(Candidate.None, releaseCandidate(release, target(version = "0.9.0")))
        assertEquals(
            Candidate.None,
            releaseCandidate(release("v0.9.0", "koi-0.9.0-arm64-v8a.apk", prerelease = true), target()),
        )
    }

    @Test
    fun `新版本没有这台设备的安装包`() {
        val release = release("v0.9.0", "koi-0.9.0-armeabi-v7a.apk")
        assertEquals(Candidate.Error(UpdateError.NO_APK), releaseCandidate(release, target()))
    }

    @Test
    fun `测试版的安装包名里带版本号`() {
        assertEquals("0.9.0", testApkVersion("koi-ci-0.9.0-arm64-v8a.apk", "-arm64-v8a.apk"))
        // 标准版的后缀不会把无遥测版认进来
        assertNull(testApkVersion("koi-ci-0.9.0-no-telemetry-arm64-v8a.apk", "-arm64-v8a.apk"))
        assertEquals("0.9.0", testApkVersion("koi-ci-0.9.0-no-telemetry-arm64-v8a.apk", "-no-telemetry-arm64-v8a.apk"))
        assertNull(testApkVersion("koi-0.9.0-arm64-v8a.apk", "-arm64-v8a.apk"))
    }

    @Test
    fun `测试版和自己是同一个提交时没有更新`() {
        val release = release("ci", "koi-ci-0.9.0-arm64-v8a.apk", prerelease = true, target = commit)
        assertEquals(Candidate.None, testCandidate(release, target(commit = commit.take(7))))
        val found = testCandidate(release, target(commit = "fedcba9")) as Candidate.Found
        assertEquals(commit, found.commit)
        assertEquals("0.9.0", found.versionName)
        // 正式版收测试版时没有提交号，都当作候选，再问 GitHub 先后
        assertTrue(testCandidate(release, target()) is Candidate.Found)
    }

    @Test
    fun `测试版的提交号认不出时不更新`() {
        val release = release("ci", "koi-ci-0.9.0-arm64-v8a.apk", prerelease = true, target = "main")
        assertEquals(Candidate.None, testCandidate(release, target()))
    }

    @Test
    fun `SHA-256 先用摘要，没有时从 SHA256SUMS 找`() {
        assertEquals(sha, sha256Of(asset("a.apk"), checksums = null))
        val other = "cd".repeat(32)
        val sums = "$other  b.apk\n${sha.uppercase()} *a.apk\n"
        assertEquals(sha, sha256Of(asset("a.apk", digest = null), sums))
        assertNull(sha256Of(asset("c.apk", digest = null), sums))
        assertNull(sha256Of(asset("a.apk", digest = "md5:abc"), checksums = null))
    }

    @Test
    fun `解析 GitHub 返回的发布`() {
        val json = """
            {"tag_name":"v0.9.0","target_commitish":"main","draft":false,"prerelease":false,
             "published_at":"2026-12-21T08:00:00Z","html_url":"https://example.invalid",
             "assets":[{"name":"koi-0.9.0-arm64-v8a.apk","size":27000000,
                        "browser_download_url":"https://example.invalid/koi-0.9.0-arm64-v8a.apk",
                        "digest":"sha256:$sha","uploader":{"login":"x"}}]}
        """.trimIndent()
        val release = GitHubJson.decodeFromString(GitHubRelease.serializer(), json)
        assertEquals("v0.9.0", release.tagName)
        assertEquals(27_000_000L, release.assets.single().size)
        assertEquals(1_797_840_000_000L, parseTime(release.publishedAt))
        assertNull(parseTime("yesterday"))
    }
}
