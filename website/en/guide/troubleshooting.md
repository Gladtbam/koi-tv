# Troubleshooting and feedback

## Report a problem

Report problems and suggest improvements in [Issues](https://github.com/Gladtbam/koi-tv/issues). For playback problems, include:

- the device model and system version;
- the server type and version;
- playback info: open **Playback info** in the player controls during playback and take a photo of the decoding, subtitles and network speed. With Jellyfin, you can also upload the diagnostic report to the server log and copy it from there;
- a photo of the page **Settings → About → Device capabilities**.

## Playback info

Press **Playback info** in the player controls during playback to see how video and audio are decoded, how subtitles are rendered, which fonts are missing and have been replaced, the network speed and more. With Jellyfin, you can upload the diagnostic report to the server log. Include this information when you report a playback problem.

## Device capabilities

**Settings → About → Device capabilities** lists what this device can play: the highest resolution, frame rate and decoding method for each video format, the screen's resolution, refresh rate and HDR support, the audio it can pass through, and the performance tier Koi has given it. Check here if you want to know why a video is transcoded. When you report a playback problem, include a photo of this page.

## Error reports

The first time you open Koi, a page explains what Koi stores on the TV and what it connects to. It doesn't ask you to agree to any terms. Press **Continue** to go on. In the standard build, this page also has an **Error reports** switch, which is off by default. When it is on and Koi crashes, freezes or has a playback problem, Koi sends the developer where the error happened, the Koi version, the device model, the system version, and the video and audio formats. Reports don't include titles, server addresses or accounts. You can turn this on or off at any time in **Settings → About → Error reports**.

When it is off and Koi crashes, the details of that one error are stored on the TV. The next time you open Koi, it asks whether to send that report. See the [privacy policy](../privacy.md) for details. You can also read the privacy policy and terms of use in **Settings → About**.
