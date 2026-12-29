# Quality and picture

## Playback method and quality

By default, Koi plays the original file directly. Video that the device's hardware can't decode (such as HEVC 10-bit, Hi10P, VC-1 and MPEG-2) is first decoded in software on the device. Dolby, DTS and similar audio is decoded with FFmpeg or passed through to the receiver. In the cases below, the server has to help. Koi still renders the subtitles, and they are never burned into the picture. The player controls show the method and the reason:

- **Server remuxing**: the video is copied as is, and only the container changes or the audio is processed. This happens, for example, when you choose an external audio track, when the player can't read the file format, or when the device doesn't support an audio format. It is very little work for the server.
- **Server transcoding**: the video is encoded again. This happens, for example, when the device can't decode the video, when software decoding can't keep up, when you choose a lower quality or the network is too slow, or when HDR is converted to SDR.

Server transcoding needs an account that is allowed to transcode video. Remuxing only needs one of these permissions: remuxing, video transcoding or audio transcoding. If a permission is missing, Koi tells you why. Ask the server administrator to turn it on in the user settings.

### Quality

If your account is allowed to transcode video, the player controls have a **Quality** button. It switches between the original quality and several lower ones, which helps on a slow network or away from home. Choose the quality playback starts with in **Settings → Playback → Default quality**. To use a different quality at home and away, also set **Default quality on external addresses**. It applies when Koi is connected to an internet address of the server or through a proxy. With a local network address, **Default quality** still applies. A domain name is judged by where it points: if it points to a local network address, it counts as local.

### Transcoding to HEVC

When you choose a lower quality, or the quality is lowered for a slow network, Koi asks the server for HEVC first if the TV can decode HEVC in hardware. It looks clearer than H.264 at the same bitrate. The server has to allow HEVC encoding in its transcoding settings. If it doesn't, or if the result won't play, Koi automatically uses H.264. HDR videos still use H.264.

### Lower quality on slow networks

Turn this on in **Settings → Playback**. When the quality is **Original**, Koi then measures the network speed to the server before playback starts, and uses a lower quality if the bitrate of the original file is too high for it. It doesn't measure if your account isn't allowed to transcode video.

### When software decoding can't keep up

If software decoding keeps dropping frames and your account is allowed to transcode video, the server takes over. Koi remembers this kind of video (such as VC-1 1080p) and has the server transcode it from the start in future. Without the permission, the video keeps playing on the device, and Koi warns you that it may stutter. **Settings → Playback → Clear decoding records** clears these records so that Koi tries again.

### Video decoding

If hardware decoding gives a garbled or green picture or freezes without an error, open the **Picture** panel on the player controls and change **Video decoding** to **Software decoding** or **Server transcoding**. It is remembered for each series. Choose **Automatic** to go back. Software decoding goes up to 1080p at 30 frames per second. Server transcoding needs an account that is allowed to transcode video.

### Dolby Vision

If the device supports Dolby Vision, videos play in Dolby Vision. If not, Koi plays the HDR10 picture in Profile 7 (common on Blu-ray discs) and Profile 8.1 videos, without server transcoding. Profile 5 has no HDR10 picture, so it needs a device that supports Dolby Vision, or server transcoding.

### HDR video

If the TV doesn't support HDR, the picture has to be converted to SDR. When the system does this, the picture looks washed out on some devices. You can choose how to convert it in **Settings → Playback → HDR video**:

- **Automatic** (default): converts to SDR on this device if the system reports that the TV doesn't support HDR and the decoder can convert. Otherwise the video plays as is.
- **Don't convert**: always plays as is. Choose this if the TV supports HDR but doesn't switch to HDR mode.
- **Convert to SDR on this device**: the decoder converts the picture, with no extra work for the server. It needs Android 12 or later, and whether it works depends on the device's decoder. If it can't convert, the server does it. If your account isn't allowed to transcode video, the video plays as is.
- **Convert to SDR on the server**: needs permission to transcode video, and tone mapping has to be enabled on the server for the colors to look right.

Open **Playback info** while an HDR video is playing. The **HDR** row shows whether the picture is converted and whether the decoder can do it. The **Screen** row shows which kinds of HDR the TV supports, as reported by the system.

## Several versions

When the server has several versions of a title (such as 4K and 1080p), Koi chooses the highest resolution this device can play directly. If the TV doesn't support HDR and there is an SDR version of 1080p or higher, Koi uses the SDR one. If none can play directly, Koi prefers a version whose video doesn't have to be encoded again. You can choose one yourself under **Versions** on the details page. It is remembered for each series, and the next episode uses the version with the same name or resolution.

## Picture size

Choose it in the **Picture** panel on the player controls. It is remembered for each series or movie:

- **Original**: shows the whole picture, with black bars if its shape differs from the screen.
- **Trim black bars**: for videos with black bars that are part of the picture. Koi measures the bars during playback and cuts them off, so the whole picture is shown. The panel shows how much it found. If something appears in the bars again, Koi changes back at once.
- **Fill screen**: keeps the proportions and crops what doesn't fit on the screen. Good for old 4:3 films and movies with very wide bars above and below.
- **Zoom 1.33×**: some devices can't read the picture, so Koi can't measure the bars. Use this to crop them.
- **Stretch**: distorts the picture. For videos with a wrong aspect ratio.

When the picture is enlarged, dialogue in subtitles stays on the screen. Effects in ASS subtitles that are tied to the picture grow with it.

## Picture brightness

Adjust it in the **Picture** panel on the player controls. If the TV is still too bright in a dark room at its lowest setting, press Left to dim it further, 10% at a time, down to 20%, and OK to reset. Subtitles and the player controls dim too. It applies to all videos and only affects Koi. The TV's own settings don't change.

## Adjust automatically at night

Turn on **Settings → Playback → Adjust automatically at night**, and Koi dims the picture and turns on night mode when you play something during the hours you choose. When the hours are over, it returns to your usual settings. It is off by default. Once it is on, you can change the start and end times (22:00 to 7:00 by default), the picture brightness, and whether to soften loud sounds.

- If your usual picture is already darker than the night brightness, Koi doesn't make it brighter.
- The change also happens in the middle of playback when the time comes. A message appears once when Koi changes back.
- If you change the picture brightness or night mode by hand during these hours, it applies to this viewing only. Your usual settings don't change.

## Refresh rate and resolution

With **Settings → Playback → Match screen refresh rate** on, Koi switches the screen to the video's frame rate before playback starts, so 24 fps movies and animation play more smoothly. The screen may go black for a second or two while it switches. If the TV doesn't support a matching refresh rate, Koi doesn't switch.

With **Settings → Playback → Match output resolution to the video** on, the output resolution follows the video too. For example, a 1080p video on a 4K TV is output as 1080p, and the TV or receiver upscales it. The output never goes below 1080p, and smaller videos are also output as 1080p. It is off by default. The **Display mode** row in the playback info shows the current refresh rate and whether the resolution was switched.
