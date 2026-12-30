# Supported formats

Koi plays the original file directly whenever it can. Video, audio or containers that the device can't handle are transcoded or remuxed by the server. Koi still renders the subtitles, and they aren't burned into the picture.

When the server has to help, your account needs permission. If the video has to be encoded again, it needs permission to transcode video. If it doesn't (only the container changes, an external audio track is added, or only the audio is converted), any one of these is enough: remuxing, video transcoding or audio transcoding.

## Containers

- **Direct play**: MKV, WebM, MP4, MOV, MPEG-TS, AVI, FLV, OGG and MPEG-PS (VOB).
- **Remuxed by the server**: M2TS, RMVB, WMV and other containers.

## Video

- **Hardware decoding**: what the device supports, commonly H.264, HEVC, VP9, AV1, MPEG-2 and VC-1. 10-bit, HDR and Dolby Vision depend on the device.
- **Software decoding**: if the device can't decode H.264, HEVC (both including 10-bit), VC-1, MPEG-2 or MPEG-4 Part 2, FFmpeg decodes them, up to 1080p at 30 fps. HDR and interlaced video are transcoded by the server instead.
- **If software decoding can't keep up**: when frames keep being dropped, the server takes over. Koi remembers this kind of video and has it transcoded from the start in future. You can clear these records in the settings.
- **Dolby Vision**: if the device doesn't support it, Profile 7 (common on Blu-ray discs) and Profile 8.1 videos play as HDR10.
- **HDR**: if the TV doesn't support it, the decoder converts the picture to SDR on the device (needs Android 12 and a decoder that supports it). In the settings you can have the server convert it instead (needs permission to transcode video).

See [Quality and picture](./guide/picture.md) for more.

## Audio

- **Passthrough**: AC-3, E-AC-3, DTS, DTS-HD and TrueHD, if the receiver or TV supports them.
- **Decoding**: without passthrough, FFmpeg decodes AAC, MP3, AC-3, E-AC-3, DTS, TrueHD, FLAC, ALAC, Opus and Vorbis for output as PCM. In the settings you can have multichannel audio converted to AC-3 instead.
- **External audio tracks**: played after the server merges them into the video.
- **When playback goes through the server**: audio the device can decode is kept as is. On Jellyfin, FLAC, ALAC, Opus and DTS are also kept as is, and the rest is converted to AC-3 or AAC. If you choose a lower quality, lossless audio is converted to a lossy format too.

See [Sound](./guide/audio.md) for more.

## Subtitles

- **ASS, SSA**: embedded, external and external MKS are all rendered by libass, using the fonts in MKV attachments, MKS files and the `[Fonts]` section of ASS files. On HD SDR video, subtitle colors are corrected by the `YCbCr Matrix` in the file header (BT.601 when it is missing), so they look the way the subtitle authors saw them; on HDR and SD video they are shown as they are.
- **SRT, WebVTT**: embedded or external, with a style you can adjust in the settings.
- **PGS**: embedded (including compressed) or external `.sup`.
- **VobSub**: embedded only.
- **Added from a phone or computer**: ASS, SSA, SRT, VTT and SUP.

See [Subtitles](./guide/subtitles.md) for more.
