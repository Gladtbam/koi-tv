# Koi

面向 Android TV 的 Jellyfin / Emby 播放器，目标是在中低端设备上也能逐帧准确地渲染 ASS 字幕。

*An Android TV player for Jellyfin and Emby, built to render ASS subtitles frame-accurately even on low-end devices.*

> 项目仍在开发中，功能和界面可能还会调整。

## 功能

- **ASS 字幕**：由 libass 渲染在视频上方的独立图层，与视频逐帧同步；字幕特效再复杂也不拖慢视频。支持内嵌和外挂 ASS、外挂 MKS 字幕（连同其中的字体），以及 PGS、VobSub 图形字幕。
- **字体**：内置 Noto Sans CJK，按字幕语言选择简体、繁体或日文字形。字幕缺字体时按字体名的风格替代，替代方式可以在设置里修改；也可以下载黑体粗体和宋体字体包，或用手机、电脑的浏览器把字体传到电视上。
- **中低端设备**：Android 8.0 起步，按设备性能调整缓冲和字幕分辨率；字幕来不及渲染时分级降低字幕质量，保证视频流畅。
- **音视频格式**：视频优先硬件解码，设备解不了的 Hi10P（10 位 H.264）、VC-1、MPEG-2 等用软件解码；AC-3、E-AC-3、DTS、TrueHD 等音频可以直通功放，不支持时用 FFmpeg 解码。详见[支持的格式](#支持的格式)。
- **服务器**：支持 Jellyfin 和 Emby（4.8 起），优先直接播放原文件；设备不支持时由服务器转码，字幕仍由 Koi 渲染，不烧录进画面。
- **播放**：跳过片头片尾、控制栏下方的章节和本季剧集、拖动进度条时的缩略图预览、自动切换屏幕刷新率、双字幕、调整字幕时间、在线搜索字幕（由服务器下载，账号要有管理字幕的权限）、按剧记住音轨和字幕、切换画质、网速不足时自动降低画质、画面比例（放大裁掉黑边、拉伸铺满）、音画同步调整、自动播放下一集（可以在设置里关掉）、播放速度（0.5–2 倍）、睡眠定时，以及压低响声、抬高对白的夜间模式（只对 Koi 自己解码的音频有效）。
- **浏览和搜索**：收藏影片和剧集，首页有收藏一行；单集、整季或整部剧可以标记为已看或未看。详情页列出演职人员，人物页显示简介和他在媒体库里的电影、剧集和客串的单集。电影所在的合集（比如系列电影）里的其他几部、以及服务器推荐的相似影片和剧集，也列在详情页下面。服务器上的本地预告片和花絮可以在详情页直接播放；特别篇单独成一季排在最后，插在正片季里的特别篇标为“特别篇 N”，不和正片集号混在一起。媒体库按观看状态、收藏和类型筛选，按首字母跳转；片名可以用拼音首字母搜索；系统带语音输入时可以语音搜索；搜索页列出最近搜过的词。首页各行的顺序和显示、侧栏里的媒体库可以在设置里按账号调整。
- **遥控**：默认按键参照 Kodi：确认键播放/暂停，长按确认键或按菜单键打开控制栏；左右键快退快进；上下键跳到下一章、上一章，没有章节时前进、后退一大步（片长的 10%，最多 10 分钟）；长按上键换音轨，长按下键换字幕。各个键按一下和长按做什么都可以在设置里改，数字键、频道键、颜色键等也能设成跳到片长的几成、切换上一集和下一集、调字幕时间、打开各个面板。也可以用手机上的 Jellyfin、Emby 应用把视频投到 Koi 上播放和控制。
- **一起看**：Jellyfin 的同步观看（SyncPlay）。在侧栏的“一起看”里新建或加入组，和别的电视、手机、电脑上的 Jellyfin 一起播放、暂停、跳转和换集，进度差得多时自动追上。Emby 没有这个功能。
- **账号和设置**：可以保存不同服务器的多个账号，打开 Koi 时先选谁在看，也可以给账号设 4 位 PIN。播放设置、遥控器按键、首页布局、字体替代规则和主题可以导出成一个文件，换电视或重装后导入。
- **屏保**：电视空闲时轮流显示媒体库里的背景图、片名和时钟。在电视的设置 → 设备偏好设置 → 屏保里选择 Koi，Koi 的设置里可以预览；有些电视和盒子的系统里没有屏保设置，这时用不了。
- **界面**：英文、简体中文和繁体中文，默认跟随系统语言，也可以在设置里固定一种；有蓝色、锦鲤红、抹茶绿、薰衣草紫和纯黑五套配色。

## 支持的格式

Koi 优先直接播放原文件。设备解不了的视频、音频或容器，由服务器转码或转封装后播放：视频要重新编码时，账号需要有视频转码权限；视频不用重新编码时（只换容器、合并外挂音轨、只转音频），有转封装、视频转码、音频转码中的任意一项即可。转码时字幕仍由 Koi 渲染，不烧录进画面。

| 类型 | 直接播放 |
| --- | --- |
| 容器 | MKV、WebM、MP4、MOV、MPEG-TS、AVI、FLV、OGG、MPEG-PS（VOB）。M2TS、RMVB、WMV 等其他容器由服务器转封装 |
| 视频 | 设备能硬件解码的格式，常见的有 H.264、HEVC、VP9、AV1、MPEG-2、VC-1；10 位、HDR 和杜比视界取决于设备。电视不支持 HDR 时，在本机由解码器转为 SDR（需要 Android 12，且解码器支持），也可以在设置里改为交给服务器转换（需要视频转码权限）。H.264（包括 10 位的 Hi10P）、VC-1、MPEG-2、MPEG-4 Part 2 设备解不了时用 FFmpeg 软件解码，最高 1080p 30 帧；隔行扫描的交给服务器转码。软件解码跟不上（持续丢帧）时改由服务器转码，并记下这类视频，以后直接转码；记录可以在设置里清除 |
| 音频 | 功放或电视支持时，AC-3、E-AC-3、DTS、DTS-HD、TrueHD 直通输出；不直通时用 FFmpeg 解码 AAC、MP3、AC-3、E-AC-3、DTS、TrueHD、FLAC、ALAC、Opus、Vorbis，PCM 直接输出。外挂音轨由服务器合进视频后播放。走服务器时，设备能解的音轨原样保留；在 Jellyfin 上 FLAC、ALAC、Opus、DTS 也原样保留，其余转成 AC-3 或 AAC，选了较低画质时无损音轨也转成有损的 |
| 字幕 | **ASS/SSA**：内嵌、外挂和外挂 MKS 都由 libass 渲染，MKV 附件、MKS 和 ASS 文件 `[Fonts]` 段里的字体都会用上。**SRT、WebVTT**：内嵌或外挂，样式可以在设置里调整。**PGS**：内嵌（包括压缩过的）或外挂 `.sup`。**VobSub**：只支持内嵌 |

## 安装

需要 Android 8.0 及以上的电视或电视盒子。每个版本在 [GitHub Releases](https://github.com/Gladtbam/koi-tv/releases) 提供三个安装包，按系统位数选择：

| 安装包 | 适用设备 |
| --- | --- |
| `koi-<版本>-armeabi-v7a.apk` | 32 位系统（多数中低端盒子） |
| `koi-<版本>-arm64-v8a.apk` | 64 位系统 |
| `koi-<版本>-universal.apk` | 不确定系统位数时使用，同时包含 32 位和 64 位，体积较大 |

三个安装包使用同一签名，新版本可以直接覆盖安装旧版本。不确定系统位数时可以先装通用包，以后改装 64 位包也能直接覆盖。

每种安装包还有一个文件名带 `no-telemetry` 的无遥测版，比如 `koi-<版本>-no-telemetry-arm64-v8a.apk`：不含错误报告功能，不向开发者发送任何数据，其他功能相同。两种版本可以互相覆盖安装。

### 更新

Koi 每天最多一次检查 GitHub 上有没有新版本，有新版本时提示，可以在电视上直接下载并安装与当前相同类型的安装包。第一次更新时，系统会要求在设置里允许 Koi 安装应用。在“设置 → 关于”中可以手动检查，也可以关闭自动检查。

打开“接收测试版更新”后，Koi 改为检查测试版：`main` 分支每次改动后自动构建，放在 [ci 预发布](https://github.com/Gladtbam/koi-tv/releases/tag/ci) 中，更新更快，但未经完整测试。测试版和正式版使用同一签名，可以互相覆盖安装；从测试版回到正式版时，要等下一个版本号更高的正式版。

## 使用

第一次打开时，选择局域网中找到的服务器，或手动输入服务器地址，然后用用户名和密码登录；Jellyfin 服务器还可以用手机或电脑上的“快速连接”登录。

字幕字体、画质、双字幕、手机遥控等功能的详细说明见 [Wiki](https://github.com/Gladtbam/koi-tv/wiki)。

## 反馈问题

请在 [Issues](https://github.com/Gladtbam/koi-tv/issues) 中反馈问题或提出建议。反馈播放问题时请写明设备型号、系统版本、服务器类型和版本，最好附上播放信息：播放时打开控制栏的“信息”，可以看到解码方式、字幕和网速等信息；连接 Jellyfin 时还可以把诊断报告上传到服务器日志，再从日志中复制出来。

## 隐私

Koi 不需要注册账号，没有广告，浏览和播放都只在电视和你自己的服务器之间进行；检查和下载更新、下载字体包时连接 GitHub。第一次打开时会显示一页说明，介绍 Koi 存什么、连哪里，不要求同意任何条款。标准版有可选的错误报告：默认关闭，可以在这页说明上开启；开启后，崩溃、卡住和播放问题的出错信息会发给开发者自己部署的 GlitchTip，不含片名、服务器地址和账号，保存 90 天。详见[隐私政策](docs/legal/privacy.zh.md)和[使用条款](docs/legal/terms.zh.md)（英文版：[Privacy Policy](docs/legal/privacy.en.md)、[Terms of Use](docs/legal/terms.en.md)），应用里也可以在“设置”中查看。

## 版本历史和计划

各版本的内容见 Wiki 的[版本历史](https://github.com/Gladtbam/koi-tv/wiki/版本历史)，安装包和更新说明见 [Releases](https://github.com/Gladtbam/koi-tv/releases)。今后的计划和已知问题见 [Koi 路线图](https://github.com/users/Gladtbam/projects/2)。

## 参与开发

构建方法、代码结构和提交规范见 [CONTRIBUTING.md](CONTRIBUTING.md)。

## 许可证

Koi 使用 [GPL-3.0-or-later](LICENSE)。

随 Koi 分发的开源组件和它们的许可证原文可以在应用的“设置 → 开源许可”中查看，原文的来源见 [feature/settings/LICENSES.md](feature/settings/LICENSES.md)。

- 音视频解码使用的 [FFmpeg](https://ffmpeg.org) 9.1 使用 LGPL-2.1-or-later，按源码原样编译，没有启用 GPL 部分；每个 Release 都附有它的源码包。
- 内置字体 [Noto Sans CJK](https://github.com/notofonts/noto-cjk)（`NotoSansCJK-Regular.ttc`，Sans2.004 版）使用 [SIL Open Font License 1.1](core/fonts/src/main/assets/fonts/NotoSansCJK-LICENSE.txt)，原样随应用分发。设置里的字体包从同一仓库原样下载（`NotoSansCJK-Bold.ttc` Sans2.004 版、`NotoSerifCJK-Regular.ttc` Serif2.003 版），许可证相同。
- 标准版的错误报告使用 [Sentry](https://github.com/getsentry/sentry-java) 的开源 SDK（MIT），报告只发往开发者自己的服务器；无遥测版不含它。
- 界面图标取自 Google 的 [Material Symbols](https://github.com/google/material-design-icons)，使用 [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0)，改动见 [ICONS.md](core/icons/ICONS.md)。
