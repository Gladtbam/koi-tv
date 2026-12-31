# Sound

Choose an audio track in the **Audio** panel on the player controls. Koi remembers it for each series. You can choose your [preferred audio language](./subtitles.md#preferred-languages) in the settings.

Night mode, volume leveling, dialogue boost, volume boost and hearing only one channel, all described below, only work for audio that Koi decodes itself. When Dolby or DTS goes straight to a receiver, make these adjustments on the receiver.

## Choose the output device

When several output devices are connected (for example, a box connected to a TV and to Bluetooth headphones), the audio panel has a **Sound output** row. Press Left or Right to choose where the sound goes, and OK to go back to automatic. Koi keeps using that device for other episodes and movies until you exit. If the device disconnects, the system decides, and when it connects again Koi goes back to it.

- With only one device connected, the row isn't shown.
- Whether Dolby and DTS can go straight to a receiver depends on the device you choose. If they can't, Koi decodes them first.
- The system on some TVs and boxes ignores the choice, or lists speakers that don't exist. If there is no sound, press OK to go back to automatic.

## Audio sync

On Bluetooth speakers, soundbars and some TVs, the sound lags behind the picture. Adjust it in the audio panel: Left if the sound lags, Right if it leads, 0.05 seconds at a time, up to 1 second, and OK to reset. It applies to all videos and also works with audio passthrough. Each output device has its own value: adjust Bluetooth speakers, USB audio devices, the receiver and the TV speakers once each, and Koi uses the right value when you switch devices.

## Night mode

Lowers loud sounds such as explosions and raises quiet ones such as dialogue, so you can hear clearly at low volume. Turn it on or off at the bottom of the audio panel or in **Settings → Audio → Night mode**. Both are the same setting. A change takes effect right away and stays on for later playback. It only works for audio that Koi decodes itself. It has no effect when Dolby or DTS goes straight to a receiver, and the audio panel says so. Use the receiver's own night mode for that.

## Volume leveling

Volume differs a lot from title to title, so you have to change the TV volume each time. With **Settings → Audio → Volume leveling** on (it is also at the bottom of the audio panel), Koi measures loudness during playback and gradually brings titles to a similar volume. The contrast between loud and quiet within a title doesn't change. It is off by default.

- Loud titles are lowered quickly. Quiet ones are raised only after Koi has measured them for longer. The most it raises is 9 dB, and the most it lowers is 12 dB.
- After you have watched 10 minutes (or a third of a short video), the measured loudness is stored on the TV for the series or movie, and the next time Koi adjusts from the start. It is deleted when you sign out of the account.
- Some systems make 5.1 and 7.1 audio 6 dB quieter when they mix it down to stereo. Koi makes up for that too.
- **Leveling** in the playback info shows how much is being adjusted now.
- It only works for audio decoded on this device. Audio passed through to a receiver can't be adjusted, but you can use the receiver's own volume leveling. To lower sudden loud sounds and raise quiet dialogue, use night mode.

## Dialogue boost

When a 5.1 or 7.1 track plays on TV speakers, dialogue is often too quiet. Choose **Low**, **Medium** or **High** with Left and Right in the audio panel, or in **Settings → Audio → Dialogue boost**. Both are the same setting, and a change takes effect right away. It raises the center channel, which carries the dialogue, and has no effect on stereo tracks. It also has no effect when Dolby or DTS goes straight to a receiver, and the audio panel says so.

## Volume boost

When a video is too quiet even with the TV volume at maximum, raise it with Left and Right under **Volume boost** in the audio panel, 3 dB at a time, up to 12 dB, and OK to reset. Loud parts are held back automatically, so the sound doesn't distort. It is remembered for each series. It has no effect when Dolby or DTS goes straight to a receiver. Turn up the receiver instead.

## Hear only one channel

Some old films with both Cantonese and Mandarin carry one language in the left channel and the other in the right, so you hear both at once. Press Left or Right in the **Channels** row of the audio panel and choose **Left only** or **Right only**. Both speakers then play the side you chose, remembered for each series. Only stereo tracks have this row, and it has no effect on audio passthrough.

## Audio passthrough

By default, what the system reports decides whether Dolby, DTS and similar audio is passed through to the receiver or decoded by Koi. Some TV boxes report this wrongly, and passthrough then gives no sound. If that happens, choose in **Settings → Audio → Audio passthrough**:

- **Automatic** (default): go by what the system reports.
- **Off**: Koi decodes everything before output.
- **By format**: switches for AC-3, E-AC-3, DTS, DTS-HD and TrueHD separately. Koi decodes the ones you turn off.

## Multichannel audio as Dolby Digital

Some receivers and soundbars only support Dolby Digital (AC-3), so 5.1 and 7.1 tracks in AAC, FLAC and similar formats can only be output as stereo. With **Settings → Audio → Multichannel audio as Dolby Digital** on, Koi converts these tracks to Dolby Digital 5.1 before output. Dialogue boost, night mode and volume boost still work. Nothing is converted if the device can't output Dolby Digital, or if you change the playback speed.

## PCM output channels

Some devices report more channels than they can really output, so you miss dialogue or surround sound. In that case, choose fewer in **Settings → Audio → PCM output channels**, and Koi mixes the extra channels in. It doesn't affect passthrough or audio converted to Dolby Digital.

## Keep 24-bit audio

24-bit FLAC, TrueHD and similar tracks are output at their original precision instead of being reduced to 16 bits. This is on by default. When “Output” in the playback info says PCM 32-bit float, it is in use; that format holds 24-bit sound without loss.

- Output is still 16-bit while night mode, dialogue boost, volume leveling, volume boost, hearing only one channel or another playback speed is in use. It switches back by itself afterwards, with a short pause in the sound.
- Output is also 16-bit when “PCM output channels” is set to fewer channels than the track has, or when the device reports that it only supports 16 bits.
- 5.1 and 7.1 tracks use this only when the system can output each channel separately at this depth (Android 10 and up). Otherwise they stay at 16 bits, so they aren't mixed down to stereo.
- The system and the device decide how many bits finally reach the receiver or headphones.
- If you hear noise or nothing at all, turn off “Settings → Audio → Keep 24-bit audio”.

## When the first moment of sound is missing

Some receivers and soundbars need a moment to react when playback starts or after you seek, so there is no sound for the first half second to two seconds. In **Settings → Audio → Silence before sound starts**, choose 0.5 seconds, 1 second or 2 seconds. Koi then sends that much silence before the sound, and the picture waits too, so you don't miss the start. It is off by default. It works for decoded audio and for Dolby Digital and Dolby Digital Plus passthrough, but not for DTS and TrueHD passthrough. When you watch together, no silence is sent, so that you don't fall behind the others.

## Sound test

In **Settings → Audio → Sound test**, check your wiring and adjust the audio sync:

- **Test each speaker**: lists as many speakers as the current settings can output separately. Play them all in turn or test just one. With **Multichannel audio as Dolby Digital** on, the test plays as Dolby Digital 5.1.
- **Adjust audio sync**: plays a clip in a loop. A ball flashes and beeps as it crosses the middle line. If the two don't happen together, adjust with Left and Right. The result is the same value as **Audio sync** in the audio panel during playback, remembered for each output device.

If only stereo is listed, check the receiver connection and **PCM output channels**.
