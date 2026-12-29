package io.github.gladtbam.koi.server.jellyfin

import io.github.gladtbam.koi.core.model.PlaybackPermissions
import kotlinx.serialization.json.Json
import org.jellyfin.sdk.model.api.UserDto
import org.jellyfin.sdk.model.api.UserPolicy
import org.junit.Assert.assertEquals
import org.junit.Test

class JellyfinPermissionsTest {

    private val json = Json { ignoreUnknownKeys = true }

    private companion object {
        /** 转码的三项也是必须有的。 */
        const val OTHERS = ""","EnablePlaybackRemuxing":true,"EnableVideoPlaybackTranscoding":true,""" +
            """"EnableAudioPlaybackTranscoding":true"""

        /** SDK 的模型里必须有的其余字段，和权限无关。 */
        val REQUIRED = listOf(
            "IsAdministrator", "IsHidden", "IsDisabled", "EnableUserPreferenceAccess",
            "EnableRemoteControlOfOtherUsers",
            "EnableSharedDeviceControl", "EnableRemoteAccess", "EnableLiveTvManagement", "EnableLiveTvAccess",
            "EnableMediaPlayback", "ForceRemoteSourceTranscoding", "EnableContentDeletion", "EnableContentDownloading",
            "EnableSyncTranscoding", "EnableMediaConversion", "EnableAllDevices", "EnableAllChannels",
            "EnableAllFolders",
            "EnablePublicSharing",
        ).joinToString(",") { "\"$it\":false" } +
            ""","InvalidLoginAttemptCount":0,"LoginAttemptsBeforeLockout":-1,"MaxActiveSessions":0,""" +
            """"RemoteClientBitrateLimit":0,"SyncPlayAccess":"CreateAndJoinGroups",""" +
            """"AuthenticationProviderId":"a","PasswordResetProviderId":"p""""
    }

    @Test
    fun `从用户策略里读出转封装、视频转码、音频转码三项`() {
        val policy = json.decodeFromString(
            UserPolicy.serializer(),
            """{$REQUIRED,"EnablePlaybackRemuxing":true,""" +
                """"EnableVideoPlaybackTranscoding":false,"EnableAudioPlaybackTranscoding":false}""",
        )
        assertEquals(
            PlaybackPermissions(remux = true, videoTranscoding = false, audioTranscoding = false),
            policy.toPlaybackPermissions(),
        )
    }

    @Test
    fun `管理字幕的权限只看允许管理字幕这一项`() {
        fun policy(enabled: Boolean) = json.decodeFromString(
            UserPolicy.serializer(),
            """{$REQUIRED,"EnablePlaybackRemuxing":true,"EnableVideoPlaybackTranscoding":true,""" +
                """"EnableAudioPlaybackTranscoding":true,"EnableSubtitleManagement":$enabled}""",
        )
        assertEquals(true, policy(true).toPlaybackPermissions().remoteSubtitles)
        assertEquals(false, policy(false).toPlaybackPermissions().remoteSubtitles)
    }

    @Test
    fun `没有策略时当作都允许`() {
        val policy: UserPolicy? = null
        assertEquals(PlaybackPermissions.ALL, policy.toPlaybackPermissions())
        // 管理字幕不在“都允许”里，读不到就不显示入口
        assertEquals(false, policy.toPlaybackPermissions().remoteSubtitles)
    }

    @Test
    fun `账号信息里写明是不是管理员，没有策略时当作不是`() {
        fun administrator(policy: String) = json.decodeFromString(
            UserDto.serializer(),
            """{"Id":"00000000-0000-0000-0000-000000000099","HasPassword":true,"HasConfiguredPassword":true,""" +
                """"HasConfiguredEasyPassword":false$policy}""",
        ).toAccountInfo().administrator

        val policy = REQUIRED.replace("\"IsAdministrator\":false", "\"IsAdministrator\":true") + OTHERS
        assertEquals(true, administrator(""","Policy":{$policy}"""))
        assertEquals(false, administrator(""","Policy":{$REQUIRED$OTHERS}"""))
        assertEquals(false, administrator(""))
    }
}
