package io.github.gladtbam.koi.core.model

/** 量到的到服务器的网速，每秒比特。 */
data class Bandwidth(
    /** 读原文件时有多快：允许多连接加载的服务器是几个连接加起来的。 */
    val total: Long,
    /** 只用一个连接时有多快。服务器转出来的流只能用一个连接读。 */
    val single: Long = total,
)
