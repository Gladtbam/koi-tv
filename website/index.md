---
layout: home
hero:
  name: Koi
  text: Android TV 上的 Jellyfin / Emby 播放器
  tagline: 在中低端设备上也能逐帧准确地渲染 ASS 字幕。免费、开源，没有广告。
  image:
    src: /logo.svg
    alt: Koi
  actions:
    - theme: brand
      text: 下载和安装
      link: /guide/install
    - theme: alt
      text: 使用说明
      link: /guide/connect
    - theme: alt
      text: GitHub
      link: https://github.com/Gladtbam/koi-tv
features:
  - title: ASS 字幕
    details: 由 libass 渲染，与视频逐帧同步，特效再复杂也不拖慢视频。支持 MKS、PGS、VobSub，还有双字幕、字幕时间校正和缺字体替代。
    link: /guide/subtitles
    linkText: 字幕
  - title: 中低端设备
    details: Android 8.0 起步，1 GB 内存的盒子也能用。按设备性能调整缓冲和字幕分辨率，来不及时先降低字幕质量，保证视频流畅。
    link: /guide/picture
    linkText: 画质和画面
  - title: 优先直接播放
    details: 视频优先硬件解码，解不了的 HEVC 10 位、Hi10P、VC-1 等用软件解码；杜比、DTS 可以直通功放。都不行时才请服务器转码。
    link: /formats
    linkText: 支持的格式
  - title: 看剧省事
    details: 自动跳过片头片尾，服务器没有数据时自己听出来；自动播放下一集；换电视、换手机都能接着看。
    link: /guide/playback
    linkText: 续播和连播
  - title: 遥控器好用
    details: 默认按键参照 Kodi，每个键都能改。也支持鼠标、触摸和手机遥控，搜索时可以在手机上打字。
    link: /guide/controls
    linkText: 遥控器和控制栏
  - title: 一家人用
    details: 多个服务器、多个账号，可以分别上 PIN 锁；给老人和孩子的简洁界面；几台电视同步设置。
    link: /guide/accounts
    linkText: 账号和 PIN
screenshot:
  src: /screenshots/zh/effects.jpg
  alt: 播放画面：ASS 特效字幕
---

<h2 class="shots-title">看看界面</h2>

<div class="shots">
<figure><img src="/screenshots/zh/home.jpg" alt="首页" loading="lazy" width="1280" height="720"><figcaption>首页</figcaption></figure>
<figure><img src="/screenshots/zh/series.jpg" alt="剧集页" loading="lazy" width="1280" height="720"><figcaption>剧集页</figcaption></figure>
<figure><img src="/screenshots/zh/controls.jpg" alt="控制栏" loading="lazy" width="1280" height="720"><figcaption>控制栏</figcaption></figure>
<figure><img src="/screenshots/zh/subtitles.jpg" alt="字幕面板" loading="lazy" width="1280" height="720"><figcaption>字幕面板</figcaption></figure>
<figure><img src="/screenshots/zh/light.jpg" alt="浅色主题" loading="lazy" width="1280" height="720"><figcaption>浅色主题</figcaption></figure>
<figure><img src="/screenshots/zh/settings.jpg" alt="设置" loading="lazy" width="1280" height="720"><figcaption>设置</figcaption></figure>
</div>

Koi 在开发中使用了 AI 辅助。

截图里的影片是 Blender 基金会的开源电影，播放画面上的字幕是为截图写的，见[截图素材](/credits)。
