# Resuming and playing on

## Rewind on resume

When you continue from where you left off, or resume after a pause of more than 5 minutes, Koi can go back a few seconds to help you pick up the story. Choose 5, 10 or 30 seconds in **Settings → Playback → Rewind on resume**. By default it doesn't go back. It also doesn't go back when you change the quality or when the network reconnects. When you watch together, Koi follows the group's position.

## Resume when Koi opens

Turn on **Settings → Interface → Resume when Koi opens**, and Koi picks up what you didn't finish last time as soon as it opens. If you finished it, the next episode plays. Press Back to go to the home page, or to the library you chose as the [page shown when Koi opens](appearance.md). It is off by default, and you can combine it with **Open Koi when the TV starts**.

- An account with a PIN lock asks for the PIN first. With **Choose account at startup** on, you first choose who is watching.
- If you come back within half an hour of leaving Koi, nothing plays by itself.
- Koi stays on the home page if you are watching together, if the server can't be reached, or if that episode is playing on another device.

## Continue on another device

Move what you are watching to a phone, a computer or another TV. First open the Koi, Jellyfin or Emby app or web page on that device with the same account. Then open **More → Continue on another device** on the player controls and choose the device from the list. It continues from the current position, with the same version, audio track and subtitles.

- This TV stops only once the other device has started playing. If it hasn't started after 20 seconds, playback goes on here and a message tells you. If you paused, disconnected your headphones or turned off the TV in the meantime, it stays paused.
- Devices that are playing something else are listed too. Choosing one replaces what is playing there. Apps that don't support remote control aren't listed.
- Subtitles added from a phone are stored only on this TV, so they don't move with the video.
- You can't do this while watching together. With **Play without saving progress** you can, but the other device records progress as usual.

To go the other way, from another device to the TV, see [Continue from another device](./browse.md#continue-from-another-device).

## Play without saving progress

Choose **Play without saving progress** on the details page, or hold OK on a card and choose it from the menu. The title plays from the start. Progress, watched marks and watch history aren't sent to the server, and it doesn't appear under **Continue watching**. Use it when you play something for someone else, or when you rewatch an episode and don't want to disturb your progress. The next episode that plays automatically isn't recorded either. Everything returns to normal when you stop playing.

- Watching together is always recorded. Leave the group first.
- During playback, a server administrator may still see that this TV is reading a file.
- The audio track and subtitles you choose are still remembered for the series.

## See and clear remembered choices

For every series (and every movie), Koi remembers the version, audio track, subtitles, picture size, video decoding, volume boost and sound channel you chose. **Remembered choices** on the details page lists what is remembered for this title. Press an item to clear it, or clear everything with the last one. Playback then follows your settings again. The button isn't shown when nothing is remembered.

How much the subtitles are moved earlier or later is remembered for each file, so you find it on the details page of the movie or of that episode, not on the series page. The loudness Koi measures to even out the volume isn't a choice, so it isn't listed or cleared.

## Skip intros and credits

When playback reaches an intro, credits or a preview of the next episode, a small see-through prompt appears in the lower right corner and goes away after a few seconds. Press OK while it is showing to skip. If the server has intro and credits segments (for example, from the Intro Skipper plugin), Koi uses them. If not, it goes by chapter names (OP, ED, Opening, Ending, Preview and so on). While the player controls or a panel are open, the prompt is hidden. It comes back when you close them, if the segment is still playing.

In **Settings → Playback**, you can set **Skip intro**, **Skip credits** and **Skip previews and recaps** separately:

- **Ask** (default): a prompt appears, and OK skips.
- **Skip automatically**: skips right away. Press Back within a few seconds to return to where you were, even if the next episode has already started. Koi doesn't skip automatically if you jump into an intro yourself or resume in the middle of one. It also doesn't when you watch together, so that it doesn't make the whole group jump.
- **Don't ask**: plays everything as usual.

With **Always play the first intro of a season** turned on, the first episode of each season only asks, even if **Skip intro** is set to skip automatically. That way you can watch the new intro once. Skipping starts with the second episode. It is off by default.

If nothing follows the credits, skipping them goes straight to the next episode. If auto-play of the next episode is off, playback ends.

### Recognize intros and credits

If the server has no intro or credits data and the chapter names don't help either, Koi compares the sound of the episodes in a series and treats the part they all share as the intro or credits. After you have watched two episodes (including the intro and the credits), Koi offers to skip from the next episode on, three or four seconds into the intro.

- With **Skip automatically**, Koi at first only asks about intros it has recognized. Once you have pressed OK to skip one, it skips automatically from then on. If you undo an automatic skip with Back, it goes back to only asking.
- It only works for audio that Koi decodes itself. It can't recognize anything when Dolby or DTS goes straight to a receiver. It also can't help with a series that has a different intro in every episode.
- The sound data it compares is stored only on the TV, and Koi doesn't request any extra data from the server. Nothing is stored with **Play without saving progress**.
- It is on by default. You can turn it off in **Settings → Playback → Recognize intros and credits**.

## Auto-play next episode

When an episode ends, the next one starts right away with the same audio and subtitle choices. If you turn off **Settings → Playback → Auto-play next episode**, playback stops at the end of the episode. When the next episode starts, its number and title appear at the top left for a few seconds, also when you get there with the previous or next button. If you don't want this, turn off **Show which episode is starting** in **Settings → Playback**.

If the server knows where specials belong, it places them between regular episodes or at the end of a season, and Koi plays them in that order. Turn on **Settings → Playback → Skip specials between episodes**, and auto-play and the previous and next buttons only go to regular episodes. If you choose a special yourself, nothing is skipped, and the specials after it keep playing. It is off by default. It doesn't affect playback queues sent from your phone or watching together.

Shortly before the end, Koi loads the details of the next episode and the start of its video, so the picture appears faster. Devices with little memory only load the details in advance. An episode that needs server transcoding isn't loaded in advance, and its subtitles are only requested when it starts.

## Auto-play next movie in collection

With **Settings → Playback → Auto-play next movie in collection** on, when a movie ends, the next one in the same collection plays, in release order. If there is no next movie in the collection, playback stops. If a movie is in several collections, the one with fewer movies comes first. It is off by default.

## Suggest what to watch next

When a movie or the last episode of a series ends and nothing else is set to play, Koi opens **What to watch next**. It lists other titles in the same collection first (in a large collection, only those released before and after it), then titles the server considers similar, with the ones you haven't watched at the front. Select one to open its details page, or press Back to return to the page you came from. If there is nothing to list, you go straight back to the details page.

It doesn't appear when an episode ends and only **Auto-play next episode** is off. It also doesn't appear when you watch together, when the sleep timer stops playback, or with the [simple interface](./appearance.md#simple-interface). You can turn it off in **Settings → Playback → Suggest what to watch next**.

## Films in several parts

When a film is split into several files, such as CD1 and CD2, the server lists them as one film, and the details page shows how many parts it has. When one part ends, the next one plays automatically, whatever **Auto-play next episode** is set to. The player controls show which part is playing, and **Previous part** and **Next part** switch directly. The film counts as watched only when the last part ends. If you stop halfway, **Resume** continues from the part you were in.

When you watch together, the next part doesn't play automatically.

## Playback speed

Open **Speed** on the player controls and press Left or Right to change it by 0.1x, from 0.5x to 3x. OK returns to normal speed. Above 2x, a slow box may not keep up and the picture can skip. It applies to the rest of this viewing, including the next episode that plays automatically and after you change the quality. When you stop playing, the speed returns to normal. The current speed is shown next to the time above the player controls.

To get through a short stretch quickly, set the **Press** or **Long press** of a button to **Play at 2x while held** in **Remote buttons**. The video speeds up while you hold the button and returns to the previous speed when you let go; nothing changes if it is already playing at 2x or faster. No button is set to this by default. With audio passthrough, Koi has to decode the audio itself before it can change the speed, so the sound pauses briefly when you start and when you let go.

Audio that goes straight to a receiver (Dolby and DTS passthrough) can't change speed. When you change the speed, Koi decodes the audio itself, and there may be a short pause while it switches. Passthrough comes back when you return to normal speed. When you watch together, the speed follows the group and you can't change it on your own.

## Sleep timer

**Sleep timer** on the player controls offers 15, 30, 60 and 90 minutes, or **End of this episode**. For series, there are also **1 more episode** and **2 more episodes**. With a timer in minutes, in the last minute a countdown appears in the middle of the screen and the sound slowly fades. Press any button to cancel the timer and bring the volume back. If nobody presses anything, playback stops and you return to the details page, with your progress saved as usual. With audio passthrough, Koi can't change the volume, so the sound doesn't fade. **End of this episode** stops when this episode ends, and the next one doesn't play. **1 more episode** stops after the next episode. Going to the next episode yourself counts too. These episodes play even if auto-play is off. When you watch together, this TV leaves the group when it stops, and the others keep watching.

## When headphones disconnect or the TV turns off

When Bluetooth, wired or USB headphones or speakers disconnect, playback pauses at once, so the sound doesn't come out of the TV speakers. If you turn off only the TV and not the TV box, playback also pauses about 8 seconds after the picture is lost. It doesn't play on and mark episodes you haven't seen as watched. Some TVs stay connected to the box after they turn off. The box can't tell, so playback doesn't pause.

- If the connection drops just as the episode changes, the next episode opens paused. Press Play to start it.
- Switching from one Bluetooth headset or speaker to another doesn't pause. Changing the sound from a Bluetooth headset back to the TV in the system settings does. Press Play to resume.
- When you watch together, disconnecting headphones pauses the whole group, as if you had pressed pause. If you turn off the TV, this TV leaves the group and the others keep watching.
- If Koi runs on the TV itself and you listen through a soundbar (ARC), turning off the soundbar doesn't pause. The sound moves to the TV speakers.
