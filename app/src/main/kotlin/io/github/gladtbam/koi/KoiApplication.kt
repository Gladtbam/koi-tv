package io.github.gladtbam.koi

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.SingletonImageLoader
import dagger.Lazy
import dagger.hilt.android.HiltAndroidApp
import io.github.gladtbam.koi.core.data.AccountGate
import io.github.gladtbam.koi.core.data.AddressSpeeds
import io.github.gladtbam.koi.core.data.ApplicationScope
import io.github.gladtbam.koi.core.data.ReadySession
import io.github.gladtbam.koi.core.data.ResumeOnOpen
import io.github.gladtbam.koi.core.data.ServerAddresses
import io.github.gladtbam.koi.core.data.SettingsLock
import io.github.gladtbam.koi.core.data.StoppedReports
import io.github.gladtbam.koi.core.data.TranscodePermission
import io.github.gladtbam.koi.core.data.certificates.CertificateSetup
import io.github.gladtbam.koi.core.data.dlna.CastReceiver
import io.github.gladtbam.koi.core.data.fonts.FallbackFonts
import io.github.gladtbam.koi.core.data.remote.RemoteControl
import io.github.gladtbam.koi.core.data.remote.ServerChanges
import io.github.gladtbam.koi.core.data.remote.ServerDowntime
import io.github.gladtbam.koi.core.data.sync.SettingsSync
import io.github.gladtbam.koi.core.data.syncplay.SyncPlay
import io.github.gladtbam.koi.core.model.ProxyLogins
import io.github.gladtbam.koi.core.model.ServerRoutes
import io.github.gladtbam.koi.core.model.ServerTls
import io.github.gladtbam.koi.core.model.Telemetry
import io.github.gladtbam.koi.image.KoiImageLoader
import io.github.gladtbam.koi.player.engine.DeviceTier
import io.github.gladtbam.koi.player.engine.KoiPlayerFactory
import java.net.Authenticator
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@HiltAndroidApp
class KoiApplication :
    Application(),
    SingletonImageLoader.Factory {

    /**
     * 只有它在 [onCreate] 一开始就创建。其余的都用 [Lazy]，等它开始收集以后才创建，
     * 创建时出错才记得下来。
     */
    @Inject
    lateinit var telemetry: Telemetry

    @Inject
    lateinit var deviceTier: Lazy<DeviceTier>

    @Inject
    lateinit var playerFactory: Lazy<KoiPlayerFactory>

    @Inject
    lateinit var fallbackFonts: Lazy<FallbackFonts>

    @Inject
    lateinit var remoteControl: Lazy<RemoteControl>

    @Inject
    lateinit var serverChanges: Lazy<ServerChanges>

    @Inject
    lateinit var serverDowntime: Lazy<ServerDowntime>

    @Inject
    lateinit var transcodePermission: Lazy<TranscodePermission>

    @Inject
    lateinit var certificateSetup: Lazy<CertificateSetup>

    @Inject
    lateinit var serverTls: Lazy<ServerTls>

    @Inject
    lateinit var serverRoutes: Lazy<ServerRoutes>

    @Inject
    lateinit var serverAddresses: Lazy<ServerAddresses>

    @Inject
    lateinit var syncPlay: Lazy<SyncPlay>

    @Inject
    lateinit var castReceiver: Lazy<CastReceiver>

    @Inject
    lateinit var accountGate: Lazy<AccountGate>

    @Inject
    lateinit var settingsLock: Lazy<SettingsLock>

    @Inject
    lateinit var resumeOnOpen: Lazy<ResumeOnOpen>

    @Inject
    @ApplicationScope
    lateinit var applicationScope: CoroutineScope

    @Inject
    lateinit var readySession: Lazy<ReadySession>

    @Inject
    lateinit var stoppedReports: Lazy<StoppedReports>

    @Inject
    lateinit var settingsSync: Lazy<SettingsSync>

    @Inject
    lateinit var addressSpeeds: Lazy<AddressSpeeds>

    override fun onCreate() {
        super.onCreate()
        // 最先做：用户同意过就开始收集错误报告，否则只在电视上记下崩溃
        telemetry.start()
        // 用户确认过的自签名证书也能连，要在第一次联网之前装上
        certificateSetup.get().start(applicationScope)
        // 代理要求登录时，系统来问这里
        Authenticator.setDefault(ProxyLogins { serverRoutes.get() })
        // 内置的字幕字体第一次要复制约 19 MB，先在后台做好，免得卡住第一次播放
        applicationScope.launch(Dispatchers.IO) { playerFactory.get().warmUp() }
        // 服务器有几个地址时，打开 Koi 选一个连得上的
        serverAddresses.get().start(applicationScope)
        // 打开 Koi（启动或者从后台切回来）、登录、切换账号时读一次账号的转码权限，播放前就知道能不能请求转码
        transcodePermission.get().start(applicationScope)
        // 上次退出播放时断网，没报给服务器的进度
        stoppedReports.get().start(applicationScope)
        // 开了设置同步的账号：打开 Koi 时读一次服务器上的，改了设置就写上去
        settingsSync.get().start(applicationScope)
        // 自动用最快地址的服务器，每天重新测一次
        addressSpeeds.get().start(applicationScope)
        // Jellyfin 服务器配置的后备字体，换账号时也同步
        fallbackFonts.get().start(applicationScope)
        // 在别的设备上看了什么、媒体库里多了什么时，页面自己刷新；在下面连服务器之前就开始听
        serverChanges.get().start(applicationScope)
        serverDowntime.get().start(applicationScope)
        // 手机遥控：Koi 在前台时连着服务器
        RemoteControlLauncher(this, remoteControl.get()).start(applicationScope)
        // 一起看：Koi 在前台时接收组的消息
        SyncPlayLauncher(this, syncPlay.get()).start(applicationScope)
        // 接收手机的 DLNA 投屏：设置里打开后，Koi 在前台时才接收
        CastLauncher(this, castReceiver.get()).start(applicationScope)
        registerActivityLifecycleCallbacks(
            AppForeground(countDream = false, onChange = accountGate.get()::setForeground),
        )
        // 设置停在那里、手机投来的影片盖在上面放了很久，也要重新上锁
        registerActivityLifecycleCallbacks(
            AppForeground(
                countDream = false,
                only = MainActivity::class.java,
                onChange = settingsLock.get()::setForeground,
            ),
        )
        registerActivityLifecycleCallbacks(
            AppForeground(countDream = false) { visible, activity ->
                resumeOnOpen.get().run { if (visible) onShown(main = activity is MainActivity) else onHidden() }
            },
        )
        // 屏保盖着时打不开投屏的播放页，也不算在前台
        registerActivityLifecycleCallbacks(
            AppForeground(countDream = false, onChange = castReceiver.get()::setForeground),
        )
        // 看到一半暂停、进了 Koi 的屏保时，手机遥控和一起看还要连着
        registerActivityLifecycleCallbacks(
            AppForeground(countDream = true, onChange = readySession.get()::setForeground),
        )
    }

    // Coil 第一次加载图片时才调用，那时依赖注入早已完成
    override fun newImageLoader(context: Context): ImageLoader =
        KoiImageLoader.create(context, deviceTier.get(), serverTls.get(), serverRoutes.get())
}
