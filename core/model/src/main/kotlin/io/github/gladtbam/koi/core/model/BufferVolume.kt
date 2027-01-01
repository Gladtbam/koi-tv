package io.github.gladtbam.koi.core.model

import kotlinx.serialization.Serializable

/** 放视频缓冲的 U 盘或存储卡。[id] 是它的卷标识，拔下来再插上不变；[name] 是系统给的名字，没插着时也要写得出来。 */
@Serializable
data class BufferVolume(val id: String, val name: String)
