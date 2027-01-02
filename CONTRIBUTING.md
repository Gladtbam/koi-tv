# 参与开发

## 环境

- JDK 21（运行 Gradle 用；代码编译目标为 Java 17）
- Android SDK：platform `android-37.2`、build-tools `37.0.0`
- NDK `28.2.13676358`（r28c）和 CMake `3.31.6`：没装的话 Gradle 第一次构建时会自动从 SDK 下载
- 在 `local.properties` 里写上 `sdk.dir=<SDK 路径>`，或设置环境变量 `ANDROID_HOME`
- 编译 FFmpeg 要用 bash、make、curl 和 tar，所以目前只支持在 macOS 和 Linux 上构建

`player:ffmpeg` 第一次构建时会从 ffmpeg.org 下载 FFmpeg 源码，核对 SHA-256 后编译成静态库，约一分钟。
结果放进 Gradle 构建缓存，以后只有 [build-ffmpeg.sh](player/ffmpeg/build-ffmpeg.sh)、NDK 版本或 minSdk 变了才重新编译。
FFmpeg 的版本和开启的解码器都写在这个脚本里。

常用命令：

```bash
./gradlew assembleDebug
```

```bash
./gradlew testDebugUnitTest lintDebug
```

触摸、鼠标和焦点的界面测试，还有损坏的视频和字幕文件的测试（`player:engine`），都在 `src/androidTest` 里，要在模拟器或电视上跑。CI 的“模拟器测试（各模块）”任务会开一台 Android 12 的电视模拟器跑一遍（`scripts/start-test-emulator.sh`），还会打开一次压缩过的正式版，看它能不能显示第一页（`scripts/smoke-test-release.sh`）。“模拟器测试（整个应用）”“模拟器测试（真的 Jellyfin）”和“模拟器测试（真的 Emby）”任务同时在另外三台模拟器上跑下面整个应用的测试。签名和更新测试版不等它们；失败时先看上传的报告，像是模拟器出问题就单独重跑那一个任务。改了这些地方，提交前自己也连上一台跑：

```bash
./gradlew connectedDebugAndroidTest --no-parallel
```

`app` 里另有整个应用一起测的（`WholeFlowTest`、`PlayerFlowTest`、`CastFlowTest`、`TextFitsTest`、`ReachableTest`）：测试自己开一个假的 Emby 服务器，用遥控器按键登录、浏览、播放一段带 ASS 字幕的视频，看画面和字幕有没有出来，换集、出错重试、换解码方式、换成服务器转码、断开耳机、手机投来视频时又怎样；再把界面调到最大，用三种语言逐页检查文字有没有显示不全；最后逐页从上往下走，看有没有遥控器到不了的控件。装的是单独的一份（包名以 `.e2e` 结尾），跑完就卸载，不会动设备上平时用的 Koi。加了页面、面板，或者改了界面文字后跑一遍，约七分钟：

```bash
./gradlew :app:connectedE2eAndroidTest
```

`RandomKeysTest` 用遥控器的键随机乱按，找固定步骤碰不到的崩溃、卡住和焦点丢失，平时跳过，给了分钟数才跑。每一轮用自己的种子，报告里写着，出了问题先只重放那一轮；首页布局、收藏这些会带到下一轮，重放不出来时从那次的第一个种子开始：

```bash
./gradlew :app:connectedE2eAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=io.github.gladtbam.koi.RandomKeysTest -Pandroid.testInstrumentationRunnerArguments.randomMinutes=30
```

假服务器只会按我们以为的那样回应，所以还有 `RealJellyfinTest` 和 `RealEmbyTest`：连着真的 Jellyfin、Emby 登录、播放、删除影片、重启服务器，Jellyfin 的还和另一个成员一起看，再到服务器上看记下了什么。没给服务器地址时自动跳过；CI 用 `scripts/start-test-server.sh` 在容器里开一个。自己跑时要有 Docker，Emby 的把下面的 jellyfin 换成 emby、类名换成 `RealEmbyTest`：

```bash
scripts/start-test-server.sh jellyfin
./gradlew :app:connectedE2eAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=io.github.gladtbam.koi.RealJellyfinTest -Pandroid.testInstrumentationRunnerArguments.jellyfin=http://10.0.2.2:8096
docker rm --force koi-jellyfin
```

没有 Docker 时，从 Jellyfin 或 Emby 的官网下载程序，用空的数据目录启动，再用 `scripts/setup-test-server.py` 设置。影片会真的删掉，所以每次都要重新准备；这个脚本不能用在平时看片的服务器上。

正式版开启了代码混淆和资源压缩，相关问题只在正式版构建时出现。CI 也会构建正式版，提交前可以先在本地跑一遍：

```bash
./gradlew assembleRelease
```

## 代码格式

格式由工具统一，提交前运行：

```bash
./gradlew format
```

- Kotlin 用 [ktlint](https://ktlint.github.io/ktlint/latest/)，规则写在 `.editorconfig` 里，和 Android Studio 自带的格式化基本一致：4 空格缩进，一行最多 120 列，多行参数末尾加逗号，导入按字母顺序。
- C 和 C++ 用 NDK 自带的 clang-format，规则写在 `.clang-format` 里。从 Media3 搬来的 `ffmpeg_jni.cc` 和 `androidx.media3` 包里的 Java 文件保持原样，方便和上游对照。
- 太长的行有的工具不会拆（长字符串、嵌套很深的调用），会报出文件和行号，手动换行。
- 只检查、不修改用 `./gradlew formatCheck`，只看上次检查以后改过的文件。本地的 `pre-commit` 钩子（启用方法见下文“自动检查”）和 CI 都跑它。
- 全仓库统一格式的那次提交记在 `.git-blame-ignore-revs` 里，GitHub 上看逐行作者时会自动跳过它。本地也要跳过的话执行一次：

  ```bash
  git config blame.ignoreRevsFile .git-blame-ignore-revs
  ```

## 模块

| 模块 | 内容 |
|---|---|
| `app` | 应用入口、导航（`KoiNavigation` 只把各部分接起来：页面在 `BrowseEntries` 和 `NavigationEntries` 里，左边的导航栏和从它打开的面板在 `SideNavigation` 里，开始播放都经过 `PlaybackStart`；加页面时加在对应的文件里）、依赖注入（按会话的服务器类型选用 Jellyfin 或 Emby）、图片加载；收到手机推送的播放、投屏时打开播放页；卡片上按住确认键打开的菜单（首页、媒体库和搜索共用）；系统屏保（DreamService，自己提供 Compose 要的生命周期）和设置里的屏保预览页 |
| `core:model` | 统一数据模型和服务器接口（纯 Kotlin） |
| `core:data` | 本地存储：登录会话（可以保存多个账号，连同账号能不能转码：每次打开 Koi、登录和切换账号时向服务器读一次）；会话文件 `SessionFile` 由几个仓库共用，令牌、账号的 PIN、服务器地址、请求头和代理、设置锁各管一部分，要存新的东西时放进对应的那个或者另建一个（行数有上限，`FileSizeTest`）；打开 Koi 时进登录、选账号还是首页，以及账号的 PIN（`AccountGate`，登录、换账号、退出都要经过它，不直接改 `SessionRepository`）；设置锁（`SettingsLock`，进设置、添加和退出账号的入口都要经过 `app` 里的 `SettingsGuard`）；同一台服务器的几个地址，打开 Koi 时按顺序试，核对服务器 ID 后才用（`ServerAddresses`），正在用的断了时也重新选：建连接的两处（`openServerConnection` 和 server:common 的 `forServer`）连不上时问 `ServerRoutes.findAnother`，换好后旧地址的请求都改发到新的，页面和播放页不用管；用户确认过的自签名证书（`PinnedCertificates`：系统先验证，通不过时只放行这个主机和端口上确认过的那一张；四处 HTTP 客户端都用 `ServerTls`，系统自带的 HttpURLConnection 在应用启动时换上）；给电视起的名字（`DeviceNameSetting`，连服务器和接收投屏都从这里拿设备名，设备 ID 不变）；“用手机输入”的网页（`PhoneInputServer`，由 `app` 交给 `core:ui` 的 `PhoneInputButton`，新的填写页面在保存按钮旁边放一个就行）；首选的音轨和字幕语言（`LanguagePreference`），以及按语言代码和标题判断字幕是简体、繁体还是日文（`SubtitleGlyphs`）；音轨和字幕的列表怎么排（`TrackOrder`，只影响显示，轨道对应关系要用文件里的原顺序）；每个账号的搜索历史；搜索时一起搜哪些其他服务器的账号（`OtherAccounts`，设了 PIN 的不算）；收藏、标记看过、移出“继续观看”（都经过 `UserDataActions`，存下后的通知、作废旧进度、令牌失效都在里面）；每个账号在重看哪些剧、看到哪一集（`Rewatches`，只记在电视上，服务器的看过标记不动）；首页和“打开 Koi 时接着播放”用的“接下来”（`NextUp`：服务器列出的，去掉用户不想再列出的剧；这部剧的下一集变了就重新列出）；管理员让服务器扫描媒体库、刷新资料（`ServerAdmin`）；一个页面的读取和后台刷新怎么排队（`PageLoad`）；和开始播放时的画质有关的设置（`ServerPlaybackSettings`：连外网地址时换成“外网默认画质”，不要直接读 `PlaybackSettings`）；一部片有几个版本时选哪个（`VersionChooser`：先选能直接播放的最高分辨率，按剧记住手动选的）；媒体库列表（首页和左侧导航共用一次读取）；详情页显示条目时先量好网速、记下详情，按播放后不用再等；应用内事件（观看记录变了）；导入的字体、同步服务器后备字体、下载字体包（核对 SHA-256）、缺字体的替代规则和最近缺失的字体；和手机、电脑互传文件的局域网网页（`LanServer`，收字体、收字幕、导出和导入设置、用手机登录、在手机上输入搜索词都用它）；用手机登录的表单（`PhoneLoginServer`，只在那一页打开时开着，不保存也不记录填的内容）；从手机添加的字幕（`LocalSubtitles`，按集存在电视上，文字字幕认出编码后转成 UTF-8）；各账号首页的行和自己加的行（`HomeLayoutRepository`）；几台电视之间同步设置（`SettingsSync`，存在服务器的 `DisplayPreferences` 里，默认关着；哪些设置会同步在 `SyncedSettingsCodec` 里，`PlaybackSettings` 加了新的一项要定下同不同步，两台都改过时怎么合在 `SyncRules` 里）；界面语言和界面大小（`ActivityOverrides`，在创建页面之前改语言和屏幕密度）；播放页遥控器按键的对应（只存和默认不同的部分）；名称的首字母和首字母缩写（中文用系统 ICU 按拼音归类）；手机遥控：Koi 在前台时连着服务器接收指令，离开 30 秒后断开，指令交给播放页或首页，方向键、输入文字和打开页面交给 `RemoteInput`；接收 DLNA 投屏（`dlna` 包，见 `CastReceiver`：自动发现、SOAP 和事件都是自己写的，协议部分不碰系统接口，能在 JVM 上测试；局域网里谁都能发请求，新加的输入要有上限和检查） |
| `core:designsystem` | 主题、配色、字号、通用控件、BlurHash 占位图；鼠标和触摸（`PointerRoot`）；手机应用的遥控页面按的键和输入的文字送到最上面的窗口（`RemoteInput`，和遥控器走同一条路；登录、批准登录、改服务器地址、删除影片、输入 PIN 这些页面和弹窗要用 `RefuseRemoteInput`，只让用遥控器操作） |
| `core:icons` | 界面图标，取自 Material Symbols（见 [ICONS.md](core/icons/ICONS.md)） |
| `core:fonts` | 内置字体 Noto Sans CJK：界面、SRT 字幕和 libass 缺字体时都用它；导入字体、字体包和后备字体的文件夹，字体包的固定版本，按字体名归风格，读字体名 |
| `core:telemetry` | 标准版的错误报告：用 Sentry 的 SDK 发往开发者自己部署的 GlitchTip，用户同意后才收集崩溃、卡死（包括原生库）和播放问题；没同意时只在电视上记下 Java 崩溃，下次打开时问发不发；发出前去掉网址、主机名、IP、令牌和媒体路径。无遥测版的 app 不依赖这个模块 |
| `core:testing` | 几个模块的单元测试共用的替身（账号、播放设置、播放记忆、首页布局、证书）和工具，只能用 `testImplementation` 引用。写替身时用 `by unused()`，只实现用到的方法，其余的调到就报错 |
| `core:ui` | 各页面共用的界面：媒体卡片和卡片行（横向的一行用 `FocusRestoringRow` 记住焦点，不用 `focusRestorer`：滚出屏幕再回来时它会认错卡片；整页的列表从左侧导航回来时用 `returnFocusOnEnter`；焦点所在的控件会消失时用 `refocusWhenGone`）、背景图、代替片名的标志图（`TitleLogo`，太暗看不清的改用文字）、焦点记忆、右侧的选项面板和信息面板、码率和文件大小等数值的写法、提示和输入 PIN 的对话框、确认服务器证书的对话框、音轨和字幕的列表项与文字、按下去做一件事的行和开关行（`ActionListItem`、`SwitchListItem`）、数字盘（`NumberPad`）、局域网地址和二维码（`LanAddress`，二维码由 `QrCode` 生成）、给读屏念的内容（`Speech.kt`） |
| `core:uitest` | 界面测试共用的工具：`KoiScreen` 把内容放进 Koi 的主题，按键、手指和鼠标都从系统那里送，和真的遥控器走同一条路，弹窗也收得到。给模块加上 `koi.android.uitest` 插件就能写 `src/androidTest`，不要在别处引用 |
| `feature:detail` | 详情页：电影和单集的播放、版本、音轨、字幕选择；剧集的季和集；文件信息面板；类型、制作公司和标签点进去是只列这一类的媒体库页（`TitleFacet`）；一部片播完后的“接着看什么”（`AfterPlayScreen`，合集和相似影片与详情页共用 `RelatedTitles`） |
| `feature:home` | 首页：继续观看、接下来、收藏、最近添加，以及自己加的类型、合集等行 |
| `feature:library` | 媒体库页：分页浏览媒体库、合集和文件夹，按名称、添加时间、年份、评分或最近播放排序，电影库还能按片长；按观看状态、收藏、类型、年份、标签、制作公司、音轨语言和分辨率筛选；按名称排序时右边有字母跳转栏，中文名按拼音首字母归类；剧集库有播出日历，列出接下来播出的，或者按星期几列出正在更新的（`WeeklySchedule`，按最近几集的播出日期推算，不用服务器写的星期几）；类型和制作公司总览（`FacetsScreen`，Emby 不给数量，由 `server:emby` 自己数）；观看历史（侧栏里打开，和播出日历共用按日期分组的列表）；同类作品、合集和文件夹可以加到首页 |
| `feature:login` | 连接服务器和登录页面，用手机登录，打开 Koi 时选择谁在看 |
| `feature:player` | 播放页：遥控器操作（按设置里的按键对应执行，区分按一下和长按；方向键和确认键只在控制栏收起时按对应执行）、执行手机遥控指令（播放、暂停、跳转、换集、换音轨和字幕、显示消息、停止）、暂停一会儿后显示片名和简介、控制栏（带停止按钮；在按钮那一排按下键露出章节和本季剧集两排）、跳到指定时间的面板（`TimeEntry`）、字幕面板（可选第二条字幕、从手机添加字幕）和音轨面板、片头片尾按设置提示或自动跳过（一起看时只提示）、服务器没有数据时自己认片头片尾（`OpeningFinder`：和上一集比声音，用户按提示跳过一次后才自动跳，自动跳过后被撤销的又只提示）、网速不足时自动降画质、按剧记住量到的响度（`PlaybackRecords`，由 `player:engine` 的 `VolumeLeveler` 边播边量）、量出片源自带的黑边（`BlackBarMeter`，隔一会儿截一帧画面来看，裁黑边和放对白用）、进度报告、播完后按设置自动播放下一集，后面没有了就打开“接着看什么”（`UpNext`）；向系统登记正在播放的内容，执行耳机按键和语音助手的操作（`SystemMediaSession`，不带服务器地址）；手机投来的视频没有服务器上的条目，用单独的播放页（`cast` 包），和普通播放页共用引擎参数（`EngineSettings`）、按键（`PlaybackKeys`）、控制栏的零件（`OsdFrame`）和提示（`PlaybackHints`）。直接播放、软解还是服务器转码只在 `SourceChooser` 里判断，判断时要的画质和账号权限从 `PlayPlans` 拿；播放中换画质、换解码方式、换要请服务器转的音轨都走 `SourceSwitcher`，同时只等一个；向服务器报告开始、进度和结束都在 `PlaybackReporting`；开始播放时选哪条音轨、字幕在 `StartingTracks`，和详情页共用 `core:data` 的 `AutomaticTracks`；一集自己的状态放在 `PlayingItem`，换集时整体替换；换到别的条目（上一集、下一集、播完接着放、手机投来的）和播放队列都走 `ItemSwitcher`，同时只等一个，不要另外起协程去换；读条目详情、量网速在 `ItemLoader`，新的加载会取消旧的；播放器的新建、更换和释放只在 `CurrentPlayer`，它发来的事由 `PlayerEvents` 分给各个部分；播完、跳过片尾和换集时，一起看的组、睡眠定时和播放队列听谁的在 `ItemEnding`；界面能做的操作在 `PlayerActions`，字幕、截图、逐帧、睡眠定时这些各成一组，由各自的类执行；只有普通播放页才有的按键在 `PlayerKeys`，面板和提示的开关在 `PlayerOverlays`。新功能尽量单独成类并写测试，不要加回 `PlayerViewModel` 和 `PlayerScreen` |
| `feature:screensaver` | 屏保画面：从所有媒体库随机取有背景图的电影和剧集，每张先下载好再淡入（低档设备直接切换），片名（有标志图时用标志图）和时钟每换一张换到另一侧，免得烧屏 |
| `feature:search` | 搜索页：左边是自带的键盘（`core:ui` 的 `LetterKeyboard`），输入框上按确认键才打开系统输入法；搜索所有媒体库和其他已登录的服务器，按电影、剧集、单集、视频、合集分行显示，打开别的服务器上的结果时先换到那个账号；片名和剧名可以用拼音首字母搜（Koi 自己匹配，服务器不支持）；有系统语音输入时可以语音搜索；没输入时列出最近搜过的词 |
| `feature:settings` | 设置页：先列出分类，每个分类一页，在 `category` 包里，各行用那里的 `SettingRows`；切换、添加和退出账号，PIN 锁、设置锁和启动时选择账号，服务器的其他地址，首选的音轨和字幕语言，导出和导入设置，几台电视之间同步设置的开关，自动播放下一集和网速不足时自动降画质的开关，第二条字幕的位置，文字字幕样式（字号、位置、描边和底框、颜色，带预览），字幕字体（导入、字体包、替代规则、最近缺失的字体），遥控器按键（按一下遥控器上的键，再分别选按一下和长按的操作），错误报告的开关，屏保（说明在哪选、按下预览），设备能力页（能播放的格式、HDR、直通和性能档位，由 `player:engine` 的 `DeviceCapabilities` 检测，和播放前的判断是同一套规则），存储占用页（图片缓存、字体和字幕的大小，分别清除），版本信息，隐私政策和使用条款（构建时从 `docs/legal` 复制），开源许可和许可证原文；第一次打开时的说明页（`FirstRunNotice` 记是否看过，有错误报告功能时带开关）、没开错误报告时崩溃过问这一份发不发 |
| `server:common` | Jellyfin 和 Emby 共用的约定：时间单位、去掉地址里的令牌、重定向时令牌只发给服务器自己、用户给服务器填的请求头（`CustomHeaders`，同样只发给这台服务器）、按用户填的加密 DNS 解析域名（`KoiConnections`；要连网的地方都经过 `ServerRoutes` 或 `Connections`，不直接用 `URL.openConnection()`）、分清 401 是令牌失效还是前面的代理拒绝的（`isRefusedBeforeServer`，后者不能让账号退出登录）、外挂字幕格式、HTTP 状态码换成失败原因、音轨字幕的语言和章节整理、条目换成 `MediaItem` 的规则（`mediaItem`：季号集号、进度、海报和横版图用哪张）、存在服务器上的客户端设置只改自己的键再整份写回（`DisplayPreferences`）、手机遥控页面的指令（`InterfaceCommands`）、同一个账号正在别的设备上播放什么（`ActiveSessions`） |
| `server:jellyfin` | Jellyfin 适配：发现、连接、登录、读取媒体库和详情、直连和转码播放地址、播放进度报告、接收遥控指令和一起看的消息（Koi 自己的 WebSocket 连接，见 `JellyfinSocket`）。列表的回应解析成只有卡片字段的精简类（`JellyfinDtos`），不用 SDK 的 `BaseItemDto`；改了列表请求要跟着改测试资源里的 `jellyfin-requests.txt`。媒体库的请求按用处分成首页、浏览、剧集、搜索和单个条目五个文件，对应 `MediaLibraryService` 继承的五个接口，`JellyfinLibraryService` 只把它们合起来；加接口时放进对应的那个（行数有上限，`FileSizeTest`），并加进 `LibraryRequests` |
| `server:emby` | Emby 适配（没有可用的 Kotlin SDK，用 OkHttp 直接请求接口）：内容同上，媒体库的请求同样分成五个文件，请求记在 `emby-requests.txt`；片头片尾取自章节里的标记，拖动缩略图取自 BIF 文件，开始播放后才问；遥控指令走 `/embywebsocket`；没有快速连接和日志上传 |
| `player:engine` | Media3 播放引擎、设备档位、服务器轨道和播放器轨道的对应；跳转索引只列在文件末尾第二个 SeekHead 里的 MKV 也能跳转（Media3 不支持，见 `NestedSeekHead`）；视频优先硬件解码、不支持时交给 FFmpeg，HDR 视频按设置和电视的能力请解码器转成 SDR 输出（Android 12 起，能不能转要创建一次解码器才问得到，见 `ToneMappingSupport`）；音频能直通就直通、其余一律用 FFmpeg 软解，对白增强（`DialogueBooster`）、夜间模式和音量增强（`VolumeBooster`，压住峰值不破音）处理解码后的 PCM，同一处还记下声音的特征，用来认片头片尾（`EpisodeSound`、`SoundComparison`，只存特征，不存声音），之后可以按设置编成 AC-3 输出；一集快播完时可以提前读好下一集视频的索引和开头（`VideoPreloader`，低档设备不读），不提前请求字幕和转码，免得服务器做白工；播放中断网时一直重试，不换播放器（`NetworkRecovery`）；播过的十几秒留在内存里，后退时不重新读；可以把后面几分钟的视频缓冲到存储空间（`DiskBuffer`，默认关着，临时文件一打开就从文件夹里删掉，强行结束应用也不会留下）；ASS 字幕交给 libass（[libass-android](https://github.com/peerless2012/libass-android)）渲染在视频上方，字幕指定的字体找不到时按名字的风格和设置里的替代规则换字体（默认衬线用 Noto Serif CJK，其余用内置的 Noto Sans CJK），并按字幕语言选简繁日字形；调 ASS 字号用 libass 的对白缩放，按画面位置摆的字不变，免得对不准；可以同时显示两条字幕，第二条是 ASS 时用第二个 libass 渲染器按原样式画，两条按设置上下摆开、不互相遮挡 |
| `player:ffmpeg` | FFmpeg 原生库：构建时从源码编译（[build-ffmpeg.sh](player/ffmpeg/build-ffmpeg.sh)），加上 Media3 的 FFmpeg 音频解码器（见 [SOURCES.md](player/ffmpeg/SOURCES.md)），解 AC-3、E-AC-3、DTS、TrueHD 等；视频软解是 Koi 自己写的，解码设备不支持的 H.264（主要是 Hi10P），用 OpenGL 按和字幕相同的上屏时间显示；另有把多声道 PCM 编成 AC-3 的编码器 |
| `build-logic` | Gradle 约定插件 |

启动图标是白色圆角播放键加一个红点（丹顶锦鲤头上的红斑），桌面横幅是同一个图形加“Koi”字样，都是矢量图，在 `app/src/main/res` 里。

### 改动容易漏的地方

下面几处大多用测试或编译来提醒，失败时照提示补上，不要绕过去：

- **加一项播放设置**（`PlaybackSettings`）：在 `SettingScope` 里定好它跟着人还是跟着设备，几台电视同步设置、导入设置文件都看它；再在 `SettingScopeTest` 里给它一个和默认不同的值。
- **加一项播放引擎要用的设置**：加到 `PlaybackTuning`（开始播放时读一次）或 `PlaybackAdjustments`（播放中能改）。这两个类不给默认值，普通播放页和投屏都从 `EngineSettings` 拿，不会只有一边生效。
- **加一行设置**：同时加到 `feature:settings` 的 `SettingEntries`，不然搜索设置时找不到。
- **给界面加按钮或菜单**：想一想简洁界面里要不要（`LocalInterfaceEffects.current.simple`），默认是不要。这一条没有测试提醒。
- **改电视上存的数据**：类里的字段名、选项的名字和文件名都不要改，旧版本存的要一直读得出来（`OldFormatsTest`）。
- **加一个遥控器操作**（`RemoteAction`）：`CastKeys` 里每个操作都要写明投屏有没有，不写 `else`。
- **加一项要连局域网的功能**：连接之前先问 `LocalNetworkAccess`，给手机用的网页走 `LanPageController`。Android 17 起没有用户允许时，连接要等到超时才失败。这一条没有测试提醒。
- **加一个窗口**：对话框用 `KoiDialog`，Activity 的内容包在 `PointerRoot` 里（`PointerRootTest` 检查），不然鼠标、触摸和手机应用的遥控页面都没有反应；Activity 还要用 `ProvideInterfaceEffects` 把动画和背景图两个开关传下去。
- **加动画或背景图**：自己写的动画用 `unlessDisabled()`，跟着焦点换的背景图用 `FollowingBackdrop`，用户关掉后才会停。这一条没有测试提醒。
- **改焦点和点击的规则**（`FocusMemory`、`PointerRoot`、盖在页面上的面板）：在模拟器上跑一遍界面测试。测试名里不能有空格，Android 8.0 的安装包格式不支持。列表不要拖过头，回弹时测试库会一直等下去。
- **文件的行数上限**：每个模块的每个文件都有上限，一般是 300 行，还没拆的大文件（`PlayerViewModel`、`PlayerScreen` 等）单独定，都写在 `app` 的 `FileSizeTest` 里，只往下调。新功能单独成类并写测试。界面按内容分文件（比如详情页的 `PlayableContent`、`SeriesContent`、`InfoSection`、`RelatedSections`，媒体库的 `LibraryHeader`、`ItemGrid`）。

## 计划和问题

- 今后的计划和已知问题都记在 [Issues](https://github.com/Gladtbam/koi-tv/issues) 里，计划按优先级排在 [Koi 路线图](https://github.com/users/Gladtbam/projects/2) 看板上，新开的 Issue 也加到看板里。
- 面向用户的功能说明写在[网站](#网站)上，README 只写概要，开发相关的内容写在本文件。

## 网站

https://gladtbam.github.io/koi-tv/ 是给用户看的使用说明，源文件在 `website/`，用 [VitePress](https://vitepress.dev) 生成。推送到 `main` 后由 `.github/workflows/website.yml` 构建并发布到 GitHub Pages，PR 里只构建和检查。

- 简体中文在 `website/`，英文在 `website/en/`，两边的文件一一对应，**加了功能或改了行为时两种语言一起改**，和代码放在同一个提交里。英文里的按钮和设置名称要和应用的英文界面一样（`values/strings.xml`）。
- 完成一个版本后，在两份 `changelog.md` 的最上面补一行。
- 新加一页：两种语言各写一个文件，再加到 `website/.vitepress/config.mts` 的 `guide` 里，不然侧栏里没有。
- 截图在 `website/public/screenshots/`，两种语言各一套，README 也用中文那套。只用可以公开使用的素材（来源写在 `credits.md`），不要截真实片库：海报有版权，还会露出服务器和账号。
- 隐私政策和使用条款两页直接引用 `docs/legal` 里的文件，不要在网站里另写。
- 不要放有版权的海报和剧照，也不要露出服务器地址和账号。

本地预览和检查（需要 Node.js 20 以上）：

```bash
cd website
npm ci --ignore-scripts
npm run dev     # 边改边看
npm run build   # 有指向不存在页面的链接时会失败
npm run check   # 构建后再查链接里 # 后面的标题
```

VitePress 1.x 自带的 Vite 5 有已知漏洞，`package.json` 的 `overrides` 把它换成了 Vite 6。升级 VitePress 时用 `npm audit` 看还需不需要。

## 正式版签名

正式版的签名信息从本机读取，不进仓库。每一项先找环境变量，再找 `local.properties`：

| `local.properties` | 环境变量 | 说明 |
| --- | --- | --- |
| `koi.signing.storeFile` | `KOI_SIGNING_STORE_FILE` | 密钥库路径，可以用 `~/` 开头 |
| `koi.signing.storePassword` | `KOI_SIGNING_STORE_PASSWORD` | 密钥库密码 |
| `koi.signing.keyAlias` | `KOI_SIGNING_KEY_ALIAS` | 可选，默认 `koi` |
| `koi.signing.keyPassword` | `KOI_SIGNING_KEY_PASSWORD` | 可选，默认和密钥库密码相同（PKCS12 密钥库就是这样） |

- 一项都没配时，正式版照常构建，但不签名，输出 `app-<ABI>-release-unsigned.apk`。CI 就是这种情况。
- 配了密钥库路径和密码时，输出签好名的 `app-<ABI>-release.apk`。
- 只配了一部分，或者密钥库文件不存在时，构建直接报错，免得打出没签名的包还以为签过了。

`local.properties` 和 `*.jks` 都已被 `.gitignore` 排除，但密码是明文存在 `local.properties` 里的；不想这样的话就只用环境变量。

检查签名用的证书：

```bash
"$ANDROID_HOME/build-tools/37.0.0/apksigner" verify --print-certs app/build/outputs/apk/release/app-arm64-v8a-release.apk
```

## 标准版和无遥测版

默认构建的是标准版，带可选的错误报告（`core:telemetry`）。加上 `-Pkoi.telemetry=false` 构建无遥测版：app 不依赖 `core:telemetry`，安装包里没有 Sentry 的代码和原生库，`Telemetry` 换成什么都不做的 `NoTelemetry`（两种实现分别在 `app/src/telemetry` 和 `app/src/noTelemetry`）。两种版本的包名和签名相同，可以互相覆盖安装。

```bash
./gradlew assembleRelease -Pkoi.telemetry=false
```

错误报告发往的 GlitchTip 项目 DSN 先找环境变量 `KOI_TELEMETRY_DSN`，再找 `local.properties` 里的 `koi.telemetry.dsn`。没有时标准版也不发报告、不询问用户，本机开发一般不用配。CI 和发版从仓库变量 `KOI_TELEMETRY_DSN` 读取（Settings → Secrets and variables → Actions → Variables）。DSN 本身会写进安装包，不是机密。

GlitchTip 上要把报告的保存期设为 90 天，和[隐私政策](docs/legal/privacy.zh.md)一致。改了错误报告收集的内容，要同时改隐私政策（英文、简体中文和繁体中文三份）和第一次打开时的说明文字。

## 版本号和安装包

版本号只在 `app/build.gradle.kts` 的 `versionName` 里改，格式是 `主.次.修订`，比如 `0.8.0`。开始做一个新版本时先改它，测试版就带着正在做的版本号。`versionCode` 由它算出：`(主 × 10000 + 次 × 100 + 修订) × 10`，个位按 ABI 区分。

每次构建按 ABI 输出三个安装包：

| 安装包 | 原生库 | `versionCode` 个位 | 适用设备 |
| --- | --- | --- | --- |
| `armeabi-v7a` | 32 位 | 1 | 32 位系统的电视和盒子（多数中低端盒子） |
| `arm64-v8a` | 64 位 | 2 | 64 位系统的电视和盒子 |
| `universal` | 32 位 + 64 位 | 0 | 不确定系统位数时使用 |

同一版本里 64 位包的 `versionCode` 最大，装了 32 位包或通用包的设备可以直接覆盖安装 64 位包，反过来则不行。不打包 x86 的原生库。

设置页“关于”和播放诊断报告里的版本依次显示版本名、安装包类型（通用包另注明实际以 32 位还是 64 位运行）、调试版标记和提交号，比如 `0.8.0·64 位·dd3fc36`。提交号只有 CI 构建才有：构建时由环境变量 `KOI_BUILD_COMMIT` 传入完整的提交号，写进清单。CI 和发版构建还用 `KOI_COMMIT_TIME` 传入提交的时间：应用内更新时，版本号相同的安装包按它判断新旧。

## 下载 CI 构建和发版

每次推送到 `main`，CI 完成检查后为正式版签名，把标准版和无遥测版的各三个安装包分别作为构建产物发布，保留 30 天：在 GitHub 的 Actions 页面打开该次运行，下载 `koi-<versionName>-<提交>-<ABI>` 或 `koi-<versionName>-<提交>-no-telemetry-<ABI>`（需要登录 GitHub）。它们和正式发布的版本使用同一签名，可以直接覆盖安装。未签名的安装包只在签名任务之间传递，签名完成后即删除；PR 的构建不签名，也不发布安装包。

两种版本都签完名后，`test-release` 任务把六个安装包改名为 `koi-ci-<versionName>[-no-telemetry]-<ABI>.apk`，连同 `SHA256SUMS` 和 FFmpeg 源代码放进标签为 `ci` 的预发布（不算“最新版本”）：先把新的传成草稿 `ci-next`，传完再删掉旧的、把草稿的标签换成 `ci` 发布，Release 的 `target_commitish` 就是这次的完整提交号。打开“接收测试版更新”的 Koi 从这里检查更新：读 `releases/tags/ci`，再用 `compare/<自己的提交或 v<versionName>>...<ci 的提交>` 判断是否更新。推送时 `main` 已有更新的提交，这次就不动它，由那次构建更新。

### 检查更新

正式版和 CI 构建都从 `https://api.github.com/repos/Gladtbam/koi-tv` 检查更新：没开“接收测试版更新”时读 `releases/latest`（不含预发布和草稿），按版本号比较，装着的是版本号相同的测试版时按提交比较；开了时读 `ci` 预发布，按提交比较。CI 构建默认接收测试版，`v*` 标签发布的正式版和本地构建默认不接收。按当前安装包的类型（标准版或无遥测版、ABI）选同名的安装包，核对 SHA-256（先用 GitHub 给的摘要，再找 `SHA256SUMS`），再确认包名相同、`versionCode` 不低于当前、签名证书一致，然后用 `ACTION_INSTALL_PACKAGE` 打开系统自带的安装界面。不要改用 `PackageInstaller` 的安装会话：用户确认后系统界面就会关闭，看不到安装进度，系统随后结束 Koi，看上去只是退回了桌面。Android 9、10 读还没安装的 APK 时，要同时给 `GET_SIGNATURES` 才会读证书；读不到证书时不当成签名不同，由系统安装时核对。

调试版默认不检查更新。要调试，用 `-Pkoi.update.api=<地址>` 指定一个模仿 GitHub 接口的地址，比如在电脑上起一个本地服务，模拟器里用 `http://10.0.2.2:<端口>/repos/Gladtbam/koi-tv`：

```bash
./gradlew assembleDebug -Pkoi.update.api=http://10.0.2.2:8765/repos/Gladtbam/koi-tv
```

正式发版由 `.github/workflows/release.yml` 完成，推送 `v*` 标签时触发：

1. 确认 `app/build.gradle.kts` 里的 `versionName` 是要发的版本，提交在 `main` 上；在网站的两份 `changelog.md` 里加上这个版本的一行（见[网站](#网站)）。发布说明不列提交，只链接到这一页。再写出这个版本存数据的格式，加进 `OldFormatsTest` 的 `VERSIONS`，以后的改动读不出这些数据时测试会发现：

   ```bash
   KOI_FORMATS=v0.8.0 ./gradlew :core:data:testDebugUnitTest --tests '*OldFormatsTest' --rerun
   ```

2. 打标签并推送，标签必须是 `v` 加上 `versionName`，比如 `versionName = "0.8.0"` 对应 `v0.8.0`，不一致时工作流直接失败；标签指向的提交不在 `main` 上时也一样。

   ```bash
   git tag -s v0.8.0 -m "Koi v0.8.0"
   ```

   ```bash
   git push origin v0.8.0
   ```

3. 工作流先跑一遍单元测试和 Lint，再构建标准版和无遥测版、签名、校验签名证书指纹，然后创建 Release 草稿，附上 `koi-0.8.0-armeabi-v7a.apk`、`koi-0.8.0-arm64-v8a.apk`、`koi-0.8.0-universal.apk`、对应的三个 `koi-0.8.0-no-telemetry-*.apk`、它们的 `SHA256SUMS` 和 FFmpeg 源代码。发布说明包括版本历史和使用说明的链接、安装包说明；没配仓库变量 `KOI_TELEMETRY_DSN` 时，工作流会给出警告，发布说明写明本版本的标准版尚未启用错误报告。检查无误后在 GitHub 上手动发布。

两条线都是先由 Gradle 构建未签名的 APK，再在单独的任务里用 apksigner 签名（`.github/actions/sign-apk`），签名密钥不经过 Gradle。密钥存在仓库的 `release` 环境里，这个环境只允许 `main` 分支和 `v*` 标签使用：

| Secret | 内容 |
| --- | --- |
| `KOI_SIGNING_KEYSTORE_BASE64` | 密钥库文件的 base64 |
| `KOI_SIGNING_STORE_PASSWORD` | 密钥库密码 |

## 依赖的安全告警

仓库开着 Dependabot 安全告警，没开自动升级版本的 PR：好几组依赖要一起升（AGP、Kotlin、KSP 和 Hilt；Media3 和 libass 的 Media3 扩展），单独升一个多半编不过。依赖版本照 `libs.versions.toml` 里的注释手动成组升级。

工作流里 GitHub 自己的 `actions/*` 用大版本标签，安全告警会覆盖它们；第三方的 `gradle/actions` 固定到提交号，后面注明版本，升级时两处一起改。

GitHub 不解析 Gradle 脚本，CI 的“提交依赖”任务在推送 `main` 时把各模块正式版的运行时依赖报给 GitHub，告警才覆盖得到 Gradle 依赖。FFmpeg 从源码包编译，不在其中。

## 调试字幕渲染

调试版每 10 秒在日志里写一次 ASS 字幕层的统计：上屏和漏掉的帧数、libass 每帧的耗时、提交时离视频帧上屏还剩多少时间，以及当前的降级档位和预渲染队列。降级档位变化时也会写一条。

```bash
adb logcat -s KoiAssOverlay KoiAssPrerender
```

在快的设备上可以模拟慢设备，检查降级：往调试版的私有目录写一个毫秒数，字幕每帧额外花这么久（按排版的像素数折算），删掉文件就恢复。每秒读一次，播放中改动直接生效。

```bash
adb shell "run-as io.github.gladtbam.koi.debug sh -c 'mkdir -p files/debug && echo 100 > files/debug/subtitle-extra-ms'"
```

```bash
adb shell run-as io.github.gladtbam.koi.debug rm files/debug/subtitle-extra-ms
```

## 调试音视频解码

调试版会在日志里写出每条音轨、视频轨能不能播，选上的轨道，用的解码器，送进 AudioTrack 的格式和丢掉的视频帧。
解码器名字以 `ffmpeg` 开头说明是 FFmpeg 软解（比如 `ffmpegLavc63.24.100-h264`），`c2.`、`OMX.` 开头是设备自带的解码器；
输出格式是 `passthrough …` 说明是直通，这时不经过解码器。音频除了直通都应该是 FFmpeg，
出现设备解码器说明这个格式 Koi 的 FFmpeg 没有编进去。

视频走 FFmpeg 软解时，每 10 秒还会写一条 `video gl`：上屏的帧数、晚于上屏时间才提交的帧数（`late`）、
来不及显示被丢掉的帧数、每帧上传和绘制的耗时，以及提交时离上屏最少还剩多少时间（`min margin`，负数说明晚了）。
正常播放时 `late` 应该是 0，跳转和刚开始播放的那一下例外。

```bash
adb logcat -s KoiDecoders
```

FFmpeg 软解视频时，开始播放、跳转、暂停后继续的头 10 秒不算，之后任意 30 秒里丢帧超过 5% 就算本机跟不上：
账号能转码视频时从当前位置改由服务器转码，并按“编码 + 分辨率档位”记下来（设置里的“清除解码记录”），以后同类视频直接转码。
硬解丢帧不管。在快的设备上可以模拟软解跟不上：往调试版的私有目录写一个毫秒数，FFmpeg 每解出一帧额外等这么久，删掉文件就恢复。
每秒读一次，播放中改动直接生效。

```bash
adb shell "run-as io.github.gladtbam.koi.debug sh -c 'mkdir -p files/debug && echo 60 > files/debug/video-decode-extra-ms'"
```

```bash
adb shell run-as io.github.gladtbam.koi.debug rm files/debug/video-decode-extra-ms
```

## 界面文字

- 界面上的文字都写在各模块的 `res/values/strings.xml`（英文，默认语言）、`res/values-zh/strings.xml`（简体中文）和 `res/values-b+zh+Hant/strings.xml`（繁体中文），不在代码里直接写。加、改、删一条文字时三个文件一起改，名字和占位符（`%1$s` 等）保持一致；有缺的或多的，Lint 会报 `MissingTranslation` 或 `ExtraTranslation` 错误。
- 英文文字里的引号和撇号用直的（XML 里写 `\"`、`\'`）：界面用的 Noto Sans CJK 把弯引号画成全角，don’t 中间会空出一块。
- 繁体中文用台湾的说法，不只是换字形：伺服器、影片、字型、檔案、螢幕、設定，引号用「」。
- 带数量的英文用 `<plurals>`，中文只写 `other` 一项。
- 局域网网页（`core/data` 里的 `FontUploadPage.kt`、`SubtitleUploadPage.kt`、`SettingsTransferPage.kt`、`PhoneLoginPage.kt`、`SearchInputPage.kt`、`ScreenshotPage.kt`、`PhoneInputPage.kt` 和共用的 `LanPage.kt`）在手机或电脑的浏览器里打开，语言跟着浏览器走，文字写在这几个文件里，三种语言一起改。
- 隐私政策和使用条款在 `docs/legal`，每份有英文、简体和繁体三个文件，一起改。
- 界面大小会改变屏幕的 dp 宽度：标准是 960dp，特大只有 768dp。新页面要在特大下看一遍，宽度尽量按比例或 `screenWidth()` 算，放不下的内容要能滚动。

## 读屏

电视上的读屏软件 TalkBack 跟着遥控器的焦点念，不能获得焦点的文字不会念。加新页面或控件时：

- 只有图片或图标的控件用 `spokenAs` 写明念什么；角标、进度条这些看得见的信息也要写进去。`core:ui` 的媒体卡片已经处理好。
- 页面、面板和对话框的标题用 `announced`，打开时会念。一个窗口里只放一个，出现后也不要变，几个一起变时 TalkBack 只念最后的。`SidePanelDialog`、`PromptDialog`、`PanelColumn` 有对应的参数。
- 打开之后才出现的状态、出错、结果、“再按一次确认”和过一会儿就消失的提示用 `spokenNow`。它可能打断正在念的内容，打开时就有的不要用它，接在标题后面。
- 开关用 `SwitchListItem`。焦点不动、按键就改内容的控件（左右键调数值）用 `spokenState` 写明现在的值，变了会念；按确认键切换的（收藏、看过、列表视图）用 `spokenToggle`，TalkBack 不念按下以后的变化。按下以后控件上的文字变了（展开简介、移到了第几行），用 `spokenWhenChanged`。
- 一直在变的内容不能每次都念：进度用 `spokenProgress`，每过四分之一念一次；倒数只在几个时刻念。很长的说明关掉时要停下来，用 `StopSpeakingWhenGone`。
- 按下去做一件事的行用 `ActionListItem`，不用 `ListItem`：后者每一行都会先念“未选择”。
- 焦点不要给还在屏幕外的控件，TalkBack 不理会；整个画面这类大块的控件上面盖着别的内容时不能有文字，否则 TalkBack 会把焦点拉回去。
- 改完在模拟器上打开 TalkBack 走一遍。在 TalkBack 设置的 Advanced settings → Developer settings 里打开“Display speech output”，念的内容会显示在屏幕上；测完两个都关掉。

## 旧系统和小内存盒子

最低支持 Android 8.0，很多盒子用的是平板系统，留给每个应用的内存也很少（1 GB 的盒子一般是 96 MB，有的只有 48 MB）。写新代码时：

- 弹窗用 `KoiDialog`，不直接用 `Dialog`；新的 Activity 在 `onCreate` 和窗口拿到焦点时调 `hideSystemBars()`。不然平板系统的状态栏会盖在画面上。
- 显示时间用 `core:ui` 的 `clockFormat`，不用 `DateFormat.getTimeFormat`：后者在旧系统上按系统语言写上午、下午，不管 Koi 选的界面语言。
- `ByteBuffer.allocateDirect` 占的也是 Java 内存。视频帧这样的大块数据用原生内存（见 `FfmpegVideoOutputBuffer`），缓冲大小按 `ActivityManager.memoryClass` 算。
- 列表里的卡片在内容没变时不该重组，盒子慢时移动焦点会卡：
  - `core:model` 的类型在 `compose-stability.conf` 里标成了稳定，按 `equals` 比较，不要在里面放会变的属性。
  - 每一项里不要直接读“现在焦点在哪一项”这样的状态，用 `derivedStateOf` 只看自己那一项（见媒体库网格）。
  - 卡片的回调只引用用得到的值，不引用整行或整页的数据，不然别的卡片变了它也要重组。
  - 要确认时，临时在卡片里加一个 `SideEffect` 打日志，数同一串按键前后的次数。
- 改了播放、更新、局域网网页或弹窗，在 Android 8.0（API 26）和最新版本的模拟器上各走一遍。Google 的 `system-images;android-26;default` 镜像只给每个应用 48 MB，适合检查内存。

## 分支

- `main` 保持随时可构建，不直接在上面开发。
- 新分支按 `<类型>/<简短英文描述>` 命名，例如 `feat/libass-overlay`、`fix/focus-loss`，类型与下面的提交类型一致。

## 提交信息

遵循 [Conventional Commits 1.0.0](https://www.conventionalcommits.org/zh-hans/v1.0.0/)，**描述使用中文**。

```
<类型>(<范围>): <中文描述>

<正文，可选，中文>

<脚注，可选>
```

### 规则

| 项 | 要求 |
|---|---|
| 类型 | 小写，只能是下表中的一种 |
| 范围 | 可选，小写，用模块或领域名，见下文 |
| 描述 | 必须包含中文；说明做了什么，不加句号 |
| 标题长度 | 不超过 72 个字符 |
| 破坏性变更 | 类型后加 `!`，或在脚注写 `BREAKING CHANGE: <中文说明>` |
| 正文 | 可选，与标题空一行，说明为什么这样改 |

### 类型

| 类型 | 用途 |
|---|---|
| `feat` | 新功能 |
| `fix` | 修复缺陷 |
| `perf` | 性能优化 |
| `refactor` | 重构（不改变行为） |
| `style` | 代码格式（不改变逻辑） |
| `test` | 测试 |
| `docs` | 文档 |
| `build` | 构建系统、依赖 |
| `ci` | 持续集成配置 |
| `chore` | 其他杂项 |
| `revert` | 回滚先前的提交 |

### 常用范围

`app`、`model`、`data`、`designsystem`、`icons`、`ui`、`detail`、`home`、`library`、`login`、`player`、`screensaver`、`search`、`settings`、`subtitle`、`ffmpeg`、`server`、`jellyfin`、`emby`、`build-logic`、`deps`。多级可以用斜杠，例如 `server/jellyfin`。

### 示例

```
feat(player): 按设备档位设置缓冲上限
fix(jellyfin): 修复令牌过期后不会重新登录
perf(subtitle): 预渲染队列改为按帧时间戳驱动
build(deps): 升级 Media3 到 1.11.1
docs: 补充构建环境说明
feat(jellyfin)!: 移除旧版登录方式
```

### 自动检查

- **本地**：克隆后执行一次下面的命令，每次提交时 `commit-msg` 钩子检查提交信息，`pre-commit` 钩子检查代码格式。

  ```bash
  git config core.hooksPath .githooks
  ```

- **CI**：Pull Request 中的每个提交都会用同一个脚本（`scripts/check-commit-msg.sh`）检查；代码格式用同一个 `formatCheck` 检查。

Git 自动生成的 `Merge …`、`Revert "…"` 以及 `fixup!`/`squash!` 临时提交不做检查。
