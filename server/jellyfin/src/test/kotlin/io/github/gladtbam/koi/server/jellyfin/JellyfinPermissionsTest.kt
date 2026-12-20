package io.github.gladtbam.koi.server.jellyfin

import io.github.gladtbam.koi.core.model.PlaybackPermissions
import kotlinx.serialization.json.Json
import org.jellyfin.sdk.model.api.UserPolicy
import org.junit.Assert.assertEquals
import org.junit.Test

class JellyfinPermissionsTest {

    private val json = Json { ignoreUnknownKeys = true }

    private companion object {
        /** SDK 的模型里必须有的其余字段，和权限无关。 */
        val REQUIRED = listOf(
            "IsAdministrator", "IsHidden", "IsDisabled", "EnableUserPreferenceAccess", "EnableRemoteControlOfOtherUsers",
            "EnableSharedDeviceControl", "EnableRemoteAccess", "EnableLiveTvManagement", "EnableLiveTvAccess",
            "EnableMediaPlayback", "ForceRemoteSourceTranscoding", "EnableContentDeletion", "EnableContentDownloading",
            "EnableSyncTranscoding", "EnableMediaConversion", "EnableAllDevices", "EnableAllChannels", "EnableAllFolders",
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
    fun `没有策略时当作都允许`() {
        val policy: UserPolicy? = null
        assertEquals(PlaybackPermissions.ALL, policy.toPlaybackPermissions())
    }
}
