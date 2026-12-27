package io.github.gladtbam.koi.core.data

import io.github.gladtbam.koi.core.model.ServerInfo

/** 改允不允许用几个连接同时读服务器上的视频，见 [ServerInfo.parallelLoading]。同一台服务器上的几个账号一起改。 */
fun interface ParallelLoadingSetting {
    suspend fun set(server: ServerInfo, enabled: Boolean)
}
