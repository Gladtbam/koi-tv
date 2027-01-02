# Network and buffering

## When the network drops

If the network drops during playback, the part that is already buffered plays on. Then Koi shows "Connection lost. Reconnecting…", and once the network is back, it continues from the same position. You don't have to open the video again. An error page appears only if the picture has stopped and Koi still can't connect after 3 minutes. You can then try again yourself.

If the server can't be reached when you stop playing, your position is first stored on the TV and sent once the connection is back. If the server already has newer progress (for example, because you watched on your phone afterward), it isn't overwritten.

Phone remote control, watching together and automatic page updates use a permanent connection to the server. When the TV's own network comes back, Koi reconnects right away. If only the server can't be reached, it tries again every few seconds, up to once a minute.

When playback stops to buffer for more than 1 second, the middle of the screen shows the progress and the network speed, for example "Buffering 60% · 3.2 MB/s". If the speed stays at 0, the server or the network is most likely down.

After a single stop, playback continues as soon as 2 seconds are buffered. If it stops again within ten minutes, Koi waits for 10 seconds of buffer the second time and 30 seconds each time after that, so there are fewer, longer stops. It waits one minute at most, and continues earlier when memory can't hold that much. With [buffering to storage](#buffer-to-storage) on, what is already in storage counts too. While watching together it never waits longer, so the group isn't held up.

If it is still stuck after 10 seconds, or stops three times within two minutes, Koi measures the network once with the server's speed test and shows the reason below:

- **The network is too slow**: the connection to the server is slower than the film's bitrate. If the TV uses Wi-Fi and the signal is weak, or the 2.4 GHz band is what limits the speed, that is shown too.
- **The server is reading the file too slowly**: the network is fast enough, but the server delivers the file slowly, for example because its disk is busy or the media is on cloud storage. A lower quality doesn't help; look for the cause on the server.
- **The server can't transcode fast enough**: the network is fast enough, but the server can't keep up. A lower quality can help.

It also shows how fast the film needs to load and how fast it actually does. This speed test only downloads random data and never reads extra parts of the film.

You can also show the network speed, the buffered time and the number of dropped frames in the top right corner, for example "3.2 MB/s · 48 s buffered · Dropped frames: 0". Choose this in **Settings → Playback → Network speed during playback**, or under **More** in the player controls: **With the control bar** puts it below the time, and **Always** keeps it on the screen as small see-through text while the controls are hidden. It is off by default. The speed is measured while Koi is downloading: once the buffer is full, Koi only downloads a short part now and then, and the pauses in between don't count. When that part is too short to measure, you see the last speed Koi could measure. The speed is left out while there is no measurement yet and when the whole video has been downloaded.

If your network speed varies and playback often stops to buffer, choose a larger value in **Settings → Playback → Buffer size**. The available sizes depend on the device's memory, and each one shows how much memory it uses.

Koi keeps a short stretch of what you have already watched in memory. When you go back ten seconds or so, it plays right away without buffering again. For videos with a very high bitrate, TV boxes with little memory keep less.

## When the server restarts

Before a server restarts or shuts down normally, it tells Koi. If Koi can't connect after that, the page or the playback hint says that the server is restarting instead of blaming the network. Once the server is back, a page that shows the message tries again by itself, and playback continues from the same position.

When you restart or update the server with Docker, the server only says that it is shutting down, so the message says it "may be restarting". After a power cut or a crash there is no such notice, and Koi shows the usual message. The page still tries again by itself when the server is back.

## Buffer to storage

The buffer in memory holds only a few dozen MB, which lasts just a few seconds in a 4K video with a high bitrate. With **Settings → Playback → Buffer to storage** on, Koi downloads the next few minutes of video to storage in advance, also while paused. If your network speed varies, you can pause for a while and watch once enough is stored. Going back or jumping to a part that is already downloaded doesn't need a wait either. It is off by default.

- It uses up to half of the free space (after setting aside 1 GB), and no more than 4 GB. The text under the switch shows the most it can use on this device. With too little space, it isn't available.
- It is only used when the original file plays directly, not for video transcoded by the server.
- It is cleared as soon as you stop playing. It adds to the writes on the storage chip, so leave it off if your network is fast enough.
- The playback info shows how much more is in storage.

If a USB drive or memory card is connected, turning this on also shows **Buffer location**, where you can keep these videos on that drive. That leaves the built-in storage free and saves it from extra writing. Koi uses up to 4 GB and needs about 300 MB free on the drive.

- Koi first writes a small amount to test the speed. Drives slower than 5 MB/s are too slow and aren't used. If writing turns out to be slower than downloading and less than about twice the bitrate of the video, Koi only buffers in memory for the rest of that video, as complex scenes need more than the average.
- Unplugging the drive doesn't interrupt playback. Koi then only buffers in memory. The same goes when the drive isn't connected: Koi doesn't switch to the built-in storage. After you plug it back in, Koi uses it again from the next video.
- The files are removed as soon as playback ends. If you unplug the drive during playback, what couldn't be removed stays on it until Koi uses it for buffering again.
- Koi only keeps temporary files in the folder the system gives it. It doesn't read other files on the drive and needs no permission. Some boxes don't let apps use USB drives. The setting doesn't appear there.

## Loading over several connections

When the server is on the internet, one connection often can't use the full bandwidth, and 4K videos with a high bitrate stop to buffer. With **Settings → Accounts → Load with several connections** on, Koi reads the same video over several connections at once when the download can't keep up with playback. It uses up to 4 (3 on weaker devices) and goes back to one when enough is buffered. It only applies to the server you are using now, and it is off by default.

- **Don't turn it on if the server isn't your own.** Public and paid servers often limit the number of connections and may block your account for this.
- If the server refuses several connections, Koi goes back to one right away, turns this setting off and tells you.
- It is only used when the original file plays directly. Video transcoded by the server still uses one connection, and so does video that the server redirects to another site (such as cloud storage).
- The playback info shows how many connections are in use. With this on, **Connection and speed test** also tests with several connections.

## Connection and speed test

**Settings → Accounts → Connection and speed test** shows the server address in use, the latency and the measured network speed. It also shows whether that speed is enough to play common 1080p and 4K originals directly. On Wi-Fi it also shows the band, the signal strength and the speed between the TV and the router. The signal is updated every two seconds, so you can watch it while you move things around. If the network is too slow because of the Wi-Fi, Koi says what you can do about it. Koi never reads the name of your Wi-Fi network.

The test downloads random data from the server's speed test endpoint for up to 2 seconds. It doesn't play or read any of your videos. The results allow a margin of 30%: **May stutter** means the speed is enough on average but the margin is too small. Bitrates vary from title to title, so take the results as a guide. The test measures the speed between the TV and the server. If the server itself is slow to read files (for example, because the media is on cloud storage), the test can't show that. If [Load with several connections](#loading-over-several-connections) is on for the server, the test downloads over several connections at once.
