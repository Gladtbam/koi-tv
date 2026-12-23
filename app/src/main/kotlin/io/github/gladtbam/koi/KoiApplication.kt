package io.github.gladtbam.koi

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.SingletonImageLoader
import dagger.hilt.android.HiltAndroidApp
import io.github.gladtbam.koi.core.data.AccountGate
import io.github.gladtbam.koi.core.data.ApplicationScope
import io.github.gladtbam.koi.core.data.ReadySession
import io.github.gladtbam.koi.core.data.ServerAddresses
import io.github.gladtbam.koi.core.data.StoppedReports
import io.github.gladtbam.koi.core.data.TranscodePermission
import io.github.gladtbam.koi.core.data.certificates.CertificateSetup
import io.github.gladtbam.koi.core.data.fonts.FallbackFonts
import io.github.gladtbam.koi.core.data.remote.RemoteControl
import io.github.gladtbam.koi.core.data.syncplay.SyncPlay
import io.github.gladtbam.koi.core.model.ServerTls
import io.github.gladtbam.koi.core.model.Telemetry
import io.github.gladtbam.koi.image.KoiImageLoader
import io.github.gladtbam.koi.player.engine.DeviceTier
import io.github.gladtbam.koi.player.engine.KoiPlayerFactory
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@HiltAndroidApp
class KoiApplication : Application(), SingletonImageLoader.Factory {

    @Inject
    lateinit var telemetry: Telemetry

    @Inject
    lateinit var deviceTier: DeviceTier

    @Inject
    lateinit var playerFactory: KoiPlayerFactory

    @Inject
    lateinit var fallbackFonts: FallbackFonts

    @Inject
    lateinit var remoteControl: RemoteControl

    @Inject
    lateinit var transcodePermission: TranscodePermission

    @Inject
    lateinit var certificateSetup: CertificateSetup

    @Inject
    lateinit var serverTls: ServerTls

    @Inject
    lateinit var serverAddresses: ServerAddresses

    @Inject
    lateinit var syncPlay: SyncPlay

    @Inject
    lateinit var accountGate: AccountGate

    @Inject
    @ApplicationScope
    lateinit var applicationScope: CoroutineScope

    @Inject
    lateinit var readySession: ReadySession

    @Inject
    lateinit var stoppedReports: StoppedReports

    override fun onCreate() {
        super.onCreate()
        // 最先做：用户同意过就开始收集错误报告，否则只在电视上记下崩溃
        telemetry.start()
        // 用户确认过的自签名证书也能连，要在第一次联网之前装上
        certificateSetup.start(applicationScope)
        // 内置的字幕字体第一次要复制约 19 MB，先在后台做好，免得卡住第一次播放
        applicationScope.launch(Dispatchers.IO) { playerFactory.warmUp() }
        // 服务器有几个地址时，打开 Koi 选一个连得上的
        serverAddresses.start(applicationScope)
        // 打开 Koi（启动或者从后台切回来）、登录、切换账号时读一次账号的转码权限，播放前就知道能不能请求转码
        transcodePermission.start(applicationScope)
        // 上次退出播放时断网，没报给服务器的进度
        stoppedReports.start(applicationScope)
        // Jellyfin 服务器配置的后备字体，换账号时也同步
        fallbackFonts.start(applicationScope)
        // 手机遥控：Koi 在前台时连着服务器
        RemoteControlLauncher(this, remoteControl).start(applicationScope)
        // 一起看：Koi 在前台时接收组的消息
        SyncPlayLauncher(this, syncPlay).start(applicationScope)
        registerActivityLifecycleCallbacks(AppForeground(countDream = false, accountGate::setForeground))
        // 看到一半暂停、进了 Koi 的屏保时，手机遥控和一起看还要连着
        registerActivityLifecycleCallbacks(AppForeground(countDream = true, readySession::setForeground))
    }

    // Coil 第一次加载图片时才调用，那时依赖注入早已完成
    override fun newImageLoader(context: Context): ImageLoader = KoiImageLoader.create(context, deviceTier, serverTls)
}
