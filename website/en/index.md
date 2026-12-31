---
layout: home
hero:
  name: Koi
  text: A Jellyfin and Emby player for Android TV
  tagline: Frame-accurate ASS subtitles, even on low-end devices. Free, open source, no ads.
  image:
    src: /logo.svg
    alt: Koi
  actions:
    - theme: brand
      text: Download and install
      link: /en/guide/install
    - theme: alt
      text: Guide
      link: /en/guide/connect
    - theme: alt
      text: GitHub
      link: https://github.com/Gladtbam/koi-tv
features:
  - title: ASS subtitles
    details: Rendered by libass in step with every video frame, however complex the effects. MKS, PGS and VobSub too, plus two subtitles at once, timing correction and stand-ins for missing fonts.
    link: /en/guide/subtitles
    linkText: Subtitles
  - title: Low-end devices
    details: Runs on Android 8.0 and up, on boxes with 1 GB of memory. Buffer size and subtitle resolution follow the device; when it can't keep up, subtitles lose quality before the video stutters.
    link: /en/guide/picture
    linkText: Quality and picture
  - title: Direct play first
    details: Hardware decoding where possible, software decoding for HEVC 10-bit, Hi10P, VC-1 and others, passthrough for Dolby and DTS. The server only transcodes when nothing else works.
    link: /en/formats
    linkText: Supported formats
  - title: Made for series
    details: Skips intros and credits, and recognizes them by ear when the server has no data. Plays the next episode, and picks up where you left off on another TV or phone.
    link: /en/guide/playback
    linkText: Resuming and playing on
  - title: At home on a remote
    details: Default keys follow Kodi, and every key can be changed. Mouse, touch and phone remotes work too, and you can type searches on your phone.
    link: /en/guide/controls
    linkText: Remote and player controls
  - title: For the whole household
    details: Several servers and accounts, each with its own PIN if you like, a simple interface for parents and children, and settings shared between TVs.
    link: /en/guide/accounts
    linkText: Accounts and PINs
screenshot:
  src: /screenshots/en/effects.jpg
  alt: Playback with ASS effects
---

<h2 class="shots-title">What it looks like</h2>

<div class="shots">
<figure><img src="/screenshots/en/home.jpg" alt="Home page" loading="lazy" width="1280" height="720"><figcaption>Home page</figcaption></figure>
<figure><img src="/screenshots/en/series.jpg" alt="Show page" loading="lazy" width="1280" height="720"><figcaption>Show page</figcaption></figure>
<figure><img src="/screenshots/en/controls.jpg" alt="Player controls" loading="lazy" width="1280" height="720"><figcaption>Player controls</figcaption></figure>
<figure><img src="/screenshots/en/subtitles.jpg" alt="Subtitle panel" loading="lazy" width="1280" height="720"><figcaption>Subtitle panel</figcaption></figure>
<figure><img src="/screenshots/en/light.jpg" alt="A light theme" loading="lazy" width="1280" height="720"><figcaption>A light theme</figcaption></figure>
<figure><img src="/screenshots/en/settings.jpg" alt="Settings" loading="lazy" width="1280" height="720"><figcaption>Settings</figcaption></figure>
</div>

Koi is developed with AI assistance.

The films in the screenshots are open movies by the Blender Foundation, and the subtitles over the film were written for the screenshots. See [screenshot credits](/en/credits).
