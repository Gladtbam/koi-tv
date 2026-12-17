package io.github.gladtbam.koi

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.SingletonImageLoader
import dagger.hilt.android.HiltAndroidApp
import io.github.gladtbam.koi.image.KoiImageLoader
import io.github.gladtbam.koi.player.engine.DeviceTier
import javax.inject.Inject

@HiltAndroidApp
class KoiApplication : Application(), SingletonImageLoader.Factory {

    @Inject
    lateinit var deviceTier: DeviceTier

    // Coil 第一次加载图片时才调用，那时依赖注入早已完成
    override fun newImageLoader(context: Context): ImageLoader = KoiImageLoader.create(context, deviceTier)
}
