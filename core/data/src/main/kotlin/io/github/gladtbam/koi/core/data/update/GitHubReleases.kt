package io.github.gladtbam.koi.core.data.update

import java.time.Instant
import java.time.format.DateTimeParseException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// GitHub 发布接口返回的内容里用到的部分，以及按它判断有没有新版本。都是纯函数，方便单元测试。

@Serializable
internal data class GitHubRelease(
    @SerialName("tag_name") val tagName: String,
    @SerialName("target_commitish") val targetCommitish: String? = null,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    @SerialName("published_at") val publishedAt: String? = null,
    val assets: List<GitHubAsset> = emptyList(),
)

@Serializable
internal data class GitHubAsset(
    val name: String,
    val size: Long,
    @SerialName("browser_download_url") val url: String,
    /** 上传时 GitHub 算的摘要，形如 `sha256:<64 位十六进制>`；早年上传的文件没有。 */
    val digest: String? = null,
)

/** 比较两个提交的结果；[status] 为 `ahead` 时后一个比前一个新。 */
@Serializable
internal data class GitHubComparison(val status: String)

internal val GitHubJson = Json { ignoreUnknownKeys = true }

/** 测试版预发布的标签：CI 每次构建 main 后替换其中的安装包。 */
internal const val TEST_RELEASE_TAG = "ci"

/** 发布里列出所有安装包 SHA-256 的文件，asset 没有摘要时从这里找。 */
internal const val CHECKSUMS_FILE = "SHA256SUMS"

private val FULL_COMMIT = Regex("[0-9a-f]{40}")
private val SHA256_HEX = Regex("[0-9a-f]{64}")
private val CHECKSUM_LINE = Regex("([0-9a-fA-F]{64}) [ *](.+)")

/** `v0.10.0` 或 `0.10.0` 解析成 `[0, 10, 0]`；不是三段数字时为 null。 */
internal fun parseVersion(text: String): List<Int>? {
    val parts = text.removePrefix("v").split(".")
    if (parts.size != 3) return null
    return parts.map { part -> part.toIntOrNull()?.takeIf { it >= 0 && it.toString() == part } ?: return null }
}

/** [candidate] 的版本是否比 [current] 新；认不出的版本号都不算新。 */
internal fun isNewer(candidate: String, current: String): Boolean {
    val new = parseVersion(candidate) ?: return false
    val old = parseVersion(current) ?: return true
    for (i in new.indices) {
        if (new[i] != old[i]) return new[i] > old[i]
    }
    return false
}

/** 正式版安装包的文件名：`koi-<版本><后缀>`。 */
internal fun releaseApkName(version: String, suffix: String) = "koi-$version$suffix"

/**
 * 测试版安装包的文件名是 `koi-ci-<版本><后缀>`：返回其中的版本号，不是这个后缀的安装包时为 null。
 * 版本号必须是三段数字，所以标准版的后缀不会把 `-no-telemetry-…` 的安装包也认进来。
 */
internal fun testApkVersion(name: String, suffix: String): String? {
    if (!name.startsWith("koi-ci-") || !name.endsWith(suffix)) return null
    return name.removePrefix("koi-ci-").removeSuffix(suffix).takeIf { parseVersion(it) != null }
}

/** 有的镜像把返回内容里的下载地址也改成经过它的，还原成 GitHub 的；还原后不是 GitHub 的文件不要。 */
internal fun GitHubRelease.withGitHubUrls(): GitHubRelease = copy(
    assets = assets.mapNotNull { asset ->
        val start = asset.url.lastIndexOf(GITHUB_FILES)
        if (start < 0) null else asset.copy(url = asset.url.substring(start))
    },
)

private const val GITHUB_FILES = "https://github.com/"

/** 安装包的 SHA-256：先用 GitHub 给的摘要，没有时从 [checksums]（SHA256SUMS 的内容）里找。 */
internal fun sha256Of(asset: GitHubAsset, checksums: String?): String? {
    asset.digest?.let { digest ->
        if (digest.startsWith("sha256:")) {
            digest.removePrefix("sha256:").lowercase().takeIf { SHA256_HEX.matches(it) }?.let { return it }
        }
    }
    return checksums?.lineSequence()
        ?.mapNotNull { CHECKSUM_LINE.matchEntire(it.trim()) }
        ?.firstOrNull { it.groupValues[2] == asset.name }
        ?.groupValues?.get(1)?.lowercase()
}

/** GitHub 给的时间（ISO 8601）转成毫秒；没有或认不出时为 null。 */
internal fun parseTime(text: String?): Long? = text?.let {
    try {
        Instant.parse(it).toEpochMilli()
    } catch (_: DateTimeParseException) {
        null
    }
}

/** 从一个发布里选出的结果。 */
internal sealed interface Candidate {
    data object None : Candidate

    data class Error(val error: UpdateError) : Candidate

    /** [commit] 是测试版完整的提交号，正式版为 null。 */
    data class Found(val asset: GitHubAsset, val versionName: String, val commit: String?) : Candidate
}

/**
 * 正式版：最新正式发布的版本比现在的新时，选出这台设备的安装包。
 *
 * 开发一个版本时先改版本号，所以这个版本的测试版和后来的正式版版本号相同。装着测试版时，版本号相同的也选出来，
 * 谁新谁旧还要问 GitHub，见 [needsComparison]。
 */
internal fun releaseCandidate(release: GitHubRelease, target: UpdateTarget): Candidate {
    if (release.draft || release.prerelease) return Candidate.None
    val version = release.tagName.removePrefix("v")
    if (!isNewer(version, target.versionName) && !needsComparison(version, target)) return Candidate.None
    val asset = release.assets.firstOrNull { it.name == releaseApkName(version, target.assetSuffix) }
        ?: return Candidate.Error(UpdateError.NO_APK)
    return Candidate.Found(asset, version, commit = null)
}

/** 装着的是测试版，正式版 [version] 和它版本号相同：看不出谁新，要比较提交。 */
internal fun needsComparison(version: String, target: UpdateTarget): Boolean =
    target.commit != null && version == target.versionName

/**
 * 测试版：预发布的提交和自己相同时没有更新，否则选出这台设备的安装包。
 * 提交不同时谁新谁旧还要问 GitHub，见 [AppUpdates]。
 */
internal fun testCandidate(release: GitHubRelease, target: UpdateTarget): Candidate {
    val commit = release.targetCommitish?.lowercase()?.takeIf { FULL_COMMIT.matches(it) } ?: return Candidate.None
    val own = target.commit?.lowercase()
    if (own != null && own.length >= 7 && commit.startsWith(own)) return Candidate.None
    for (asset in release.assets) {
        val version = testApkVersion(asset.name, target.assetSuffix) ?: continue
        return Candidate.Found(asset, version, commit)
    }
    return Candidate.Error(UpdateError.NO_APK)
}
