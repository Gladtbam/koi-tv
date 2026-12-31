# Troubleshooting and feedback

## Report a problem

Report problems and suggest improvements in [Issues](https://github.com/Gladtbam/koi-tv/issues). For playback problems, include:

- the device model and system version;
- the server type and version;
- playback info: open **Playback info** in the player controls during playback and take a photo of the decoding, subtitles and network speed. With Jellyfin, you can also upload the diagnostic report to the server log and copy it from there;
- a photo of the page **Settings → About → Device capabilities**.

## Can't connect to the server

When Koi can't connect, it tells you what it found:

| Message | What to check |
| --- | --- |
| The TV isn't connected to a network | Wi-Fi or the network cable in the system settings |
| Can't find the server's domain name | Whether the address is correct, and the TV's DNS settings. A new domain can take a while to work. If the TV's DNS doesn't work well, set an [encrypted DNS](./connect.md#encrypted-dns) in Koi |
| The server refused the connection | The device is on, but nothing is listening on this port. Make sure Jellyfin or Emby is running and the port is correct |
| The server didn't respond | Whether the server is turned on, whether it is on the same network as the TV, and whether a firewall blocks the connection |
| Can't connect to the server through the proxy | The address, username and password in **Settings → Accounts → Proxy**, and whether the proxy is running |
| The reverse proxy responded, but the server behind it didn't | Whether Jellyfin or Emby is running. If it has just started, wait a moment and try again |

If the server has moved to a new domain, see [When the server's address changes](./connect.md#when-the-server-s-address-changes). If its certificate can't be verified, see [Self-signed certificates](./connect.md#self-signed-certificates).

Scan the QR code below the message with your phone to open this section. The code for the whole guide is under **Settings → About → User guide**.

## Playback info

Press **Playback info** in the player controls during playback to see how video and audio are decoded, how subtitles are rendered, which fonts are missing and have been replaced, the network speed and more. With Jellyfin, you can upload the diagnostic report to the server log. Include this information when you report a playback problem.

## Device capabilities

**Settings → About → Device capabilities** lists what this device can play: the highest resolution, frame rate and decoding method for each video format, the screen's resolution, refresh rate and HDR support, the audio it can pass through, and the performance tier Koi has given it. Check here if you want to know why a video is transcoded. When you report a playback problem, include a photo of this page.

## Error reports

The first time you open Koi, a page explains what Koi stores on the TV and what it connects to. It doesn't ask you to agree to any terms. Press **Continue** to go on. In the standard build, this page also has an **Error reports** switch, which is off by default. When it is on and Koi crashes, freezes or has a playback problem, Koi sends the developer where the error happened, the Koi version, the device model, the system version, and the video and audio formats. Reports don't include titles, server addresses or accounts. You can turn this on or off at any time in **Settings → About → Error reports**.

When it is off and Koi crashes, the details of that one error are stored on the TV. The next time you open Koi, it asks whether to send that report. See the [privacy policy](../privacy.md) for details. You can also read the privacy policy and terms of use in **Settings → About**.
