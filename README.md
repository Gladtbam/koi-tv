# Koi

面向 Android TV 的 Jellyfin / Emby 播放器，目标是在中低端设备上也能逐帧准确地渲染 ASS 字幕。

*An Android TV player for Jellyfin and Emby, built to render ASS subtitles frame-accurately even on low-end devices.*

> 项目仍在开发中，功能和界面可能还会调整。安装包在 [GitHub Releases](https://github.com/Gladtbam/koi-tv/releases) 下载，选择方法见[安装包](#安装包)。

## 目标

- **ASS 字幕**：libass 渲染到视频上方的独立图层，与视频逐帧同步；视频能硬解就硬解直出，字幕再重也不拖慢视频。
- **低端设备**：Android 8.0 起步，按设备档位调整缓冲、字幕分辨率和界面动画。
- **字体**：内置 Noto Sans CJK；字幕缺字体时按字体名的风格替代（宋体、明朝体、楷体默认用 Noto Serif CJK，其余用内置的黑体），按字幕语言选择简体、繁体或日文字形。每种风格用什么替代可以在设置里换，最近播放里缺的字体也可以逐个指定。可以在设置里下载黑体粗体和宋体字体包，用手机或电脑的浏览器在局域网里把字体传到电视上，也会同步 Jellyfin 服务器配置的后备字体。
- **格式**：Media3 硬解为主，FFmpeg 负责容器解析、音频软解和兜底视频软解。
- **服务器**：支持 Jellyfin 和 Emby（4.8 起），优先直连播放，服务器从不烧录字幕。
- **界面语言**：英文和简体中文，默认跟随系统语言（其他语言显示英文），也可以在设置里固定一种。

## 模块

| 模块 | 内容 |
|---|---|
| `app` | 应用入口、导航（首页、媒体库和设置左边的导航栏）、依赖注入（按会话的服务器类型选用 Jellyfin 或 Emby）、图片加载；收到手机推送的播放时打开播放页 |
| `core:model` | 统一数据模型和服务器接口（纯 Kotlin） |
| `core:data` | 本地存储：登录会话（可以保存多个账号，连同账号能不能转码：每次打开 Koi、登录和切换账号时向服务器读一次）；媒体库列表（首页和左侧导航共用一次读取）；详情页显示条目时先量好网速、记下详情，按播放后不用再等；应用内事件（播放结束）；导入的字体、局域网上传字体、同步服务器后备字体、下载字体包（核对 SHA-256）、缺字体的替代规则和最近缺失的字体；名称的首字母和首字母缩写（中文用系统 ICU 按拼音归类）；手机遥控：Koi 在前台时连着服务器接收指令，离开 30 秒后断开，指令交给播放页或首页 |
| `core:designsystem` | 主题、配色、字号、通用控件、BlurHash 占位图 |
| `core:icons` | 界面图标，取自 Material Symbols（见 [ICONS.md](core/icons/ICONS.md)） |
| `core:fonts` | 内置字体 Noto Sans CJK：界面、SRT 字幕和 libass 缺字体时都用它；导入字体、字体包和后备字体的文件夹，字体包的固定版本，按字体名归风格，读字体名 |
| `core:ui` | 各页面共用的界面：媒体卡片和卡片行、背景图、焦点记忆、音轨和字幕的列表项与文字 |
| `feature:detail` | 详情页：电影和单集的播放、版本、音轨、字幕选择；剧集的季和集 |
| `feature:home` | 首页：继续观看、接下来、媒体库、最近添加 |
| `feature:library` | 媒体库页：分页浏览媒体库、合集和文件夹，按名称、添加时间或年份排序；按观看状态和类型筛选；按名称排序时右边有字母跳转栏，中文名按拼音首字母归类 |
| `feature:login` | 连接服务器和登录页面 |
| `feature:player` | 播放页：遥控器操作（数字键跳到片长的几成，频道键切换上一集、下一集）、执行手机遥控指令（播放、暂停、跳转、换集、换音轨和字幕、显示消息、停止）、控制栏、字幕面板（可选第二条字幕）和音轨面板、网速不足时自动降画质、进度报告、自动播放下一集 |
| `feature:search` | 搜索页：搜索所有媒体库，按电影、剧集、单集、视频、合集分行显示；片名和剧名可以用拼音首字母搜（Koi 自己匹配，服务器不支持）；有系统语音输入时可以语音搜索 |
| `feature:settings` | 设置页：切换、添加和退出账号，网速不足时自动降画质的开关，第二条字幕的位置，文字字幕样式（字号、位置、描边和底框、颜色，带预览），字幕字体（导入、字体包、替代规则、最近缺失的字体），版本信息，开源许可和许可证原文 |
| `server:jellyfin` | Jellyfin 适配：发现、连接、登录、读取媒体库和详情、直连和转码播放地址、播放进度报告、接收遥控指令（SDK 的 WebSocket） |
| `server:emby` | Emby 适配（没有可用的 Kotlin SDK，用 OkHttp 直接请求接口）：内容同上；片头片尾取自章节里的标记，拖动缩略图取自 BIF 文件；遥控指令走 `/embywebsocket`；没有快速连接和日志上传 |
| `player:engine` | Media3 播放引擎、设备档位、服务器轨道和播放器轨道的对应；视频优先硬件解码、不支持时交给 FFmpeg，音频能直通就直通、其余一律用 FFmpeg 软解；ASS 字幕交给 libass（[libass-android](https://github.com/peerless2012/libass-android)）渲染在视频上方，字幕指定的字体找不到时按名字的风格和设置里的替代规则换字体（默认衬线用 Noto Serif CJK，其余用内置的 Noto Sans CJK），并按字幕语言选简繁日字形；可以同时显示两条字幕，第二条是 ASS 时用第二个 libass 渲染器按原样式画，两条按设置上下摆开、不互相遮挡 |
| `player:ffmpeg` | FFmpeg 原生库：构建时从源码编译（[build-ffmpeg.sh](player/ffmpeg/build-ffmpeg.sh)），加上 Media3 的 FFmpeg 音频解码器（见 [SOURCES.md](player/ffmpeg/SOURCES.md)），解 AC-3、E-AC-3、DTS、TrueHD 等；视频软解是 Koi 自己写的，解码设备不支持的 H.264（主要是 Hi10P），用 OpenGL 按和字幕相同的上屏时间显示 |
| `build-logic` | Gradle 约定插件 |


## 路线

| 版本 | 内容 |
|---|---|
| v0.1 | Jellyfin 直连播放、libass 字幕、内置 Noto 字体、外挂与内嵌 ASS |
| v0.2 | 逐帧同步、预渲染与分级降级、缺字体替代 |
| v0.3 | FFmpeg 音频软解与透传、Hi10P 软解 |
| v0.4 | 图形字幕：MKV 里 zlib 压缩的 PGS、VobSub；外挂 MKS 字幕（连同里面的字体）；外挂 PGS 字幕（.sup） |
| v0.5 | 设备不支持时由服务器转码（字幕仍由 Koi 渲染，服务器不烧录）；播放信息与自动帧率；片头片尾、章节、缩略图；Emby |
| v0.6 | 字幕延迟（按文件记住）和按剧记住音轨、字幕；画质切换；精简字体管理；媒体库筛选与字母跳转；拼音首字母与语音搜索；遥控器数字键和频道键 |
| v0.7 | 手机遥控；双字幕；非 ASS 字幕样式；网速不足时自动降画质；启动和起播提速；完整字体管理 |
| v0.8 | 界面和播放控制层改版；正式图标和桌面横幅；英文界面（中文作为翻译）；按 32 位、64 位和通用三种安装包发布 |
| 以后 | 按需用 FFmpeg 解析容器（外挂 VobSub 等）；Baseline Profile（有真盒子能量出效果时再做）；上架 F-Droid 等应用商店（目前只在 GitHub Releases 发布） |

## 安装包

需要 Android 8.0 及以上的电视或电视盒子。每个版本在 [GitHub Releases](https://github.com/Gladtbam/koi-tv/releases) 提供三个安装包，按系统位数选择：

| 安装包 | 适用设备 |
| --- | --- |
| `koi-<版本>-armeabi-v7a.apk` | 32 位系统（多数中低端盒子） |
| `koi-<版本>-arm64-v8a.apk` | 64 位系统 |
| `koi-<版本>-universal.apk` | 不确定系统位数时使用，同时包含 32 位和 64 位，体积较大 |

三个安装包使用同一签名，新版本可以直接覆盖安装旧版本。不确定系统位数时可以先装通用包，以后改装 64 位包也能直接覆盖。

## 构建

需要 JDK 21 和 Android SDK（platform `android-37.0`、build-tools `37.0.0`）。第一次构建会下载 NDK 和 FFmpeg 源码并编译 FFmpeg，要联网，多花一两分钟；目前只支持在 macOS 和 Linux 上构建。

```bash
./gradlew assembleDebug
```

参与开发请先阅读 [CONTRIBUTING.md](CONTRIBUTING.md)，其中有提交信息规范。

## 许可证

[GPL-3.0-or-later](LICENSE)。

随 Koi 分发的开源组件和它们的许可证原文可以在应用的“设置 → 开源许可”里查看，原文的来源见 [feature/settings/LICENSES.md](feature/settings/LICENSES.md)。

音视频软解用的 [FFmpeg](https://ffmpeg.org) 9.1 使用 LGPL-2.1-or-later，按源码原样编译，没有启用 GPL 部分；正式发布的 Release 附有它的源码包。

内置字体 [Noto Sans CJK](https://github.com/notofonts/noto-cjk)（`NotoSansCJK-Regular.ttc`，Sans2.004 版）使用 [SIL Open Font License 1.1](core/fonts/src/main/assets/fonts/NotoSansCJK-LICENSE.txt)，原样随应用分发。设置里的字体包从同一个仓库原样下载（`NotoSansCJK-Bold.ttc` Sans2.004 版、`NotoSerifCJK-Regular.ttc` Serif2.003 版），许可证相同。

界面图标取自 Google 的 [Material Symbols](https://github.com/google/material-design-icons)，使用 [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0)，改动见 [ICONS.md](core/icons/ICONS.md)。

启动图标是白色圆角播放键加一个红点（丹顶锦鲤头上的红斑），桌面横幅是同一个图形加“Koi”字样，都是矢量图，在 `app/src/main/res` 里。
