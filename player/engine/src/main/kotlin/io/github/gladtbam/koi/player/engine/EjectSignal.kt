package io.github.gladtbam.koi.player.engine

import android.util.Log

/** 视频缓冲放在 U 盘、存储卡上的几次播放开着盘上的文件时，拔盘不让系统马上结束 Koi，见 koi_storage_signal.c。 */
internal object EjectSignal {
    private var users = 0

    private val loaded = try {
        System.loadLibrary("koiass")
        true
    } catch (e: UnsatisfiedLinkError) {
        Log.w("EjectSignal", "cannot load koiass", e)
        false
    }

    /** 打开盘上的文件之前调用，关掉以后要 [release]。挡不住时返回 false：这时不要用这个盘。 */
    @Synchronized
    fun hold(): Boolean {
        if (!loaded) return false
        if (users++ == 0) nativeIgnore(true)
        return true
    }

    @Synchronized
    fun release() {
        if (--users == 0) nativeIgnore(false)
    }

    private external fun nativeIgnore(ignore: Boolean)
}
