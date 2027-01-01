package io.github.gladtbam.koi.core.model

/** 这台电视叫什么。连接服务器、接收投屏时告诉对方，手机和其他设备的列表里显示的就是它。 */
fun interface DeviceName {
    fun current(): String
}
