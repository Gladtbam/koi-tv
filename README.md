# Koi

面向 Android TV 的 Jellyfin / Emby 播放器，在中低端设备上也能逐帧准确地渲染 ASS 字幕。免费、开源，没有广告。

**[网站和使用说明](https://gladtbam.github.io/koi-tv/)** · **[下载](https://github.com/Gladtbam/koi-tv/releases/latest)** · [支持的格式](https://gladtbam.github.io/koi-tv/formats) · [版本历史](https://gladtbam.github.io/koi-tv/changelog)

*An Android TV player for Jellyfin and Emby that renders ASS subtitles frame-accurately, even on low-end devices. [Website and guide in English](https://gladtbam.github.io/koi-tv/en/).*

> 项目仍在开发中，功能和界面可能还会调整。
>
> Koi 在开发中使用了 AI 辅助。*Koi is developed with AI assistance.*

![播放画面：ASS 特效字幕](website/public/screenshots/zh/effects.jpg)

| | |
| --- | --- |
| ![首页](website/public/screenshots/zh/home.jpg) | ![剧集页](website/public/screenshots/zh/series.jpg) |
| ![控制栏](website/public/screenshots/zh/controls.jpg) | ![字幕面板](website/public/screenshots/zh/subtitles.jpg) |

截图里的影片是 Blender 基金会的开源电影（CC BY），见[截图素材](https://gladtbam.github.io/koi-tv/credits)。

## 特点

- **ASS 字幕**：由 libass 渲染，与视频逐帧同步，特效再复杂也不拖慢视频。支持内嵌、外挂和 MKS 字幕，以及 PGS、VobSub 图形字幕；缺字体时按风格替代。
- **中低端设备**：Android 8.0 起步，1 GB 内存的盒子也能用。按设备性能调整缓冲和字幕分辨率，来不及时先降低字幕质量，保证视频流畅。
- **优先直接播放**：视频优先硬件解码，设备解不了的 HEVC 10 位、Hi10P、VC-1、MPEG-2 等用软件解码；杜比、DTS 可以直通功放。都不行时才请服务器转码，字幕也不烧录进画面。
- **看剧**：跳过片头片尾、自动播放下一集、双字幕、按剧记住音轨和字幕、几台设备之间接着看、Jellyfin 的一起看。
- **操作**：默认按键参照 Kodi，每个键都能改；也支持鼠标、触摸、手机遥控和读屏软件 TalkBack。
- **多个服务器和账号**：可以分别上 PIN 锁，给老人和孩子用的简洁界面，几台电视同步设置。
- **界面语言**：英文、简体中文和繁体中文。

全部功能和用法见[使用说明](https://gladtbam.github.io/koi-tv/guide/install)。

## 安装

需要 Android 8.0 及以上的电视或电视盒子，以及 Jellyfin 或 Emby（4.8 起）服务器。

在 [Releases](https://github.com/Gladtbam/koi-tv/releases/latest) 下载安装包：多数中低端盒子用 `armeabi-v7a`（32 位系统），64 位系统用 `arm64-v8a`，不确定时用 `universal`。文件名带 `no-telemetry` 的不含错误报告功能。之后可以在电视上直接更新，见[下载和安装](https://gladtbam.github.io/koi-tv/guide/install)。

## 反馈

请在 [Issues](https://github.com/Gladtbam/koi-tv/issues) 中反馈问题或提出建议，播放问题请附上[这些信息](https://gladtbam.github.io/koi-tv/guide/troubleshooting#反馈问题)。今后的计划和已知问题见 [Koi 路线图](https://github.com/users/Gladtbam/projects/2)。

## 隐私

Koi 不需要注册账号，浏览和播放都只在电视和你自己的服务器之间进行；更新和下载字体包时连接 GitHub。标准版有可选的错误报告，默认关闭，内容不含片名、服务器地址和账号。详见[隐私政策](docs/legal/privacy.zh.md)和[使用条款](docs/legal/terms.zh.md)（[Privacy Policy](docs/legal/privacy.en.md)、[Terms of Use](docs/legal/terms.en.md)）。

## 参与开发

构建方法、代码结构、提交规范，以及怎样修改网站，见 [CONTRIBUTING.md](CONTRIBUTING.md)。

## 许可证

Koi 使用 [GPL-3.0-or-later](LICENSE)。

随 Koi 分发的开源组件和它们的许可证原文可以在应用的“设置 → 关于 → 开源许可”中查看，原文的来源见 [feature/settings/LICENSES.md](feature/settings/LICENSES.md)。

- 音视频解码使用的 [FFmpeg](https://ffmpeg.org) 9.1 使用 LGPL-2.1-or-later，按源码原样编译，没有启用 GPL 部分；每个 Release 都附有它的源码包。
- 内置字体 [Noto Sans CJK](https://github.com/notofonts/noto-cjk)（`NotoSansCJK-Regular.ttc`，Sans2.004 版）使用 [SIL Open Font License 1.1](core/fonts/src/main/assets/fonts/NotoSansCJK-LICENSE.txt)，原样随应用分发。设置里的字体包从同一仓库原样下载（`NotoSansCJK-Bold.ttc` Sans2.004 版、`NotoSerifCJK-Regular.ttc` Serif2.003 版），许可证相同。
- 标准版的错误报告使用 [Sentry](https://github.com/getsentry/sentry-java) 的开源 SDK（MIT），报告只发往开发者自己的服务器；无遥测版不含它。
- 界面图标取自 Google 的 [Material Symbols](https://github.com/google/material-design-icons)，使用 [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0)，改动见 [ICONS.md](core/icons/ICONS.md)。
