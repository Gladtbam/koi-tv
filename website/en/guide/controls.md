# Remote and player controls

![Player controls: title and time at the top, seek bar and buttons at the bottom](/screenshots/en/controls.jpg)

## Remote buttons

The default buttons follow Kodi. Only the arrow buttons, OK, Menu and the media buttons on the remote do something. The arrow buttons and OK work this way only while the player controls are hidden. While the controls or a panel are open, they move the focus.

The first time you play something, Koi pauses first and shows on the screen what each button does. Press any button to start playing. You can see this again later in **Settings → Remote → Button guide**. If you change what a button does, the guide changes with it.

![The button guide shown the first time you play something](/screenshots/en/keys.jpg)

| Button | Press | Long press |
| --- | --- | --- |
| OK | Pause or resume. Skips while a **Skip intro** or **Skip credits** prompt is showing | Show the player controls |
| Left, Right | Go back or forward 10 seconds (you can change the number). Hold to speed up, first to 3x, then to 6x | (Holding keeps skipping) |
| Up | Next chapter. Without chapters, a big step forward (a tenth of the length, up to 10 minutes) | Next audio track |
| Down | Previous chapter. Without chapters, a big step back | Next subtitle |
| Menu | Show the player controls | |
| Play/pause, Play, Pause | Play or pause | |
| Rewind, Fast forward | Same as Left and Right | |
| Previous, Next | Previous or next chapter, if there are chapters | |
| Stop | Stop playback | |
| Back | Close the player controls or a panel. While **Go back to 12:34** is showing, return there. Press twice to stop playing | |

Holding a button for about half a second counts as a long press. While a button has a long press, a short press takes effect when you let go. The number, channel and info buttons do nothing by default. Set them yourself if you need them.

### Change what buttons do

In **Settings → Remote → Remote buttons**, choose **Add a button**, press a button on the remote, then choose what it does. Select a button that is already listed to set **Press** and **Long press** separately. You can set any button on the remote, such as Menu, the color buttons, the subtitle button and the number buttons. For example, a button can:

- Go back or forward a fixed number of seconds (one press, one skip; by default 10 seconds back and 30 seconds forward)
- Open the subtitle, audio, quality, picture, speed, sleep timer or go to time panel, show the chapters, or open the playback info
- Play at 2x while held, and return to the previous speed when you let go
- Turn night mode on or off
- Switch to the next subtitle or audio track (no panel opens; the top of the screen briefly shows which one is on now)
- Turn subtitles on or off: press once to hide them and again to bring back the same subtitle, together with the second one if you had one. This also works for subtitles you turned off in the subtitle panel. Once hidden, they stay off in the next episode of the series and the next time you watch it, and the same button brings them back (except for subtitles added from a phone: after you leave the player, choose them in the subtitle panel again)
- Add what is playing to your favorites or remove it. During an episode, this is the whole series
- Show subtitles 0.1 seconds earlier or later (same as the adjustment in the subtitle panel, remembered for each file)
- Go to the previous or next subtitle line: if you missed something, go back to the start of that line and hear it again, or jump straight to the next line. In ASS subtitles only dialogue counts, not effects. PGS and other image subtitles work too
- Go to the previous or next chapter or episode, jump to 10%, 20% and so on of the video (number buttons), return to before the last jump, or stop playback
- Step frame by frame, take a screenshot with or without subtitles, or turn on the child lock

You can change the arrow buttons and OK too, but their **Press** can't be set to **Nothing**. While a skip prompt is showing, OK still skips. A button whose action repeats while you hold it, as with Left and Right, has no long press. Back, Home, volume, power and voice belong to the system and can't be set. **Reset to default** clears all your changes.

## Use a mouse or touch

On TV boxes with an air mouse, and on projectors and all-in-one devices with a touchpad, you can click things directly. The remote keeps working as usual.

- During playback, click the picture to open the player controls, and click again to hide them. When **Skip intro** or **Skip credits** appears, click it to skip. When **Go back to 12:34** appears, click it to return there.
- Click the seek bar to jump there, or hold to drag. Swipe up or scroll the wheel on the player control buttons to bring up the chapters and this season's episodes below them.
- Click outside a panel to close it. Items you can adjust in a panel have ‹ and › on either side. Each click changes the value by one step.
- While the child lock is on, clicking does nothing except show how to unlock with the remote.

While browsing, click to open something. Holding on a card is the same as a long press of OK and opens the card's menu.

## Player controls

On the left, in order: previous episode, back, play/pause, stop, forward, next episode. Back and forward are 10 and 30 seconds by default, and the buttons show the number of seconds. On the right, in order: subtitles, audio, quality, picture, speed, sleep timer, go to time, chapters, playback info and more (overview and cast, favorites, continue on another device, frame by frame, screenshot, child lock). Above the controls you see the current time and when the video will end. At the two ends of the seek bar are the time played and the time left. While the focus is on the seek bar, Left and Right move along it. If the server provides thumbnails, you see a preview.

You can change the controls in **Settings → Playback → Control bar**:

- **Hide after**: while a video plays, the controls close 5 seconds after the last key press. You can choose 3 or 10 seconds, or keep them open until you press Back. If you keep them open, they still close when a prompt such as Skip intro has to appear in the bottom right corner and you haven't pressed a key for a few seconds, and the title and overview don't appear on pause while the controls are open. With a screen reader on, they stay open for at least 20 seconds.
- **Buttons on the right**: change their order and put away the ones you rarely use. They move to the top of **More**, under the same names, and Back takes you to **More** first. **More** itself always stays.

Press Down on the row of buttons and the controls move up to show two more rows below (as in Emby for Android TV):

- **Chapters**: the picture, name and start time of each chapter. The chapter that is playing has a progress bar at the bottom. If the server has no chapter pictures, Koi uses the seek thumbnail from the start of the chapter, and if there is none, it shows the chapter number. Select a chapter to jump to its start. The **Chapters** button on the player controls also takes you straight to this row.
- **This season**: every episode of the season. The one that is playing is marked **Now playing**. Select an episode to switch to it right away, starting from where you left off. When you watch together, the whole group switches.

Up goes back to the row above or to the buttons, and Back goes to the buttons. While the focus is in these two rows, the player controls don't hide by themselves.

## Add to favorites during playback

Under **More** in the player controls you can add what is playing to your favorites without leaving playback. During an episode there are two switches, **Favorite this episode** and **Favorite the series**.

## Frame by frame, screenshots and child lock

All of these are under **More** in the player controls. You can also put them on a button in **Remote buttons**:

- **Frame by frame**: pauses and lets you look at one frame at a time. Left and Right go back or forward one frame, and you can hold them to keep going. OK plays on from here, and Back closes it. Not available while watching together.
- **Take a screenshot**: saves the current picture with its subtitles, without the player controls. Turn off **Subtitles in screenshots** below it to save only the picture, or set a button to **Take a screenshot without subtitles**. Screenshots stay on the TV only and are kept for up to 7 days. To view them on the TV, go to **Settings → About → Screenshots**: press OK on a picture to enlarge it, use Left and Right to browse, and press OK again to delete it. Screenshots aren't tied to an account, so other accounts on this TV can see them too. To view and download them on a phone, scan the QR code under **More** while the phone is on the same local network. The page stops working when you close the panel. The system doesn't allow screenshots of protected video.
- **Child lock**: playback goes on, but the buttons on the remote do nothing. To unlock, press Up, Up, Down, Down, OK. Home and power are handled by the system and can't be locked.

## Go to time

Press **0:00** on the player controls, enter a time on the number pad, then press **Go**. Enter only digits, no colons. From right to left they are seconds, minutes and hours, so 12345 means 1:23:45. If your remote has number buttons, you can press those.

You can also set the number buttons to **Go to time** in **Remote buttons**. Pressing a number during playback then opens the panel, with that number as the first digit.

## Return to before the last jump

When a single jump is longer than a minute, for example after pressing the wrong chapter button or dragging the seek bar too far, **Go back to 12:34** appears briefly in the bottom right corner once the player controls close. Press Back to return to where you were. After several jumps in a row, it returns to where you started. A single step back or forward is never longer than 60 seconds, so it doesn't show this. Neither does skipping intros and credits.

You can also set a button to **Return to before the last jump** in **Remote buttons**. It keeps working after the hint is gone, and pressing it again takes you back to where you just were.

## How far to skip

In **Settings → Remote**, choose 5, 10, 15, 30 or 60 seconds for each of these:

- **Skip back** and **Skip forward**: for the two buttons on the player controls, headset buttons, voice assistants and phone remotes. The defaults are 10 and 30 seconds.
- **Left and Right key step**: for the Left and Right buttons during playback and on the seek bar. The default is 10 seconds. Hold to speed up, first to 3x, then to 6x.

If the picture takes a while to appear after a jump, turn on **Faster seeking** on the same page. Skipping and dragging the seek bar then stop at a nearby key frame, so Koi doesn't have to decode everything from the key frame before it. This helps most on slow devices and slow networks. The position can be off by a few seconds, at most half the distance you jumped and never more than 10 seconds. Chapters, skipping intros, jumping to a subtitle line and going to a time you enter stay exact, and nothing changes when watching together or when the server converts the video.

## Title and overview when paused

After 5 seconds on pause, the picture dims and Koi shows the title, the episode number and the overview. OK or Play resumes, Back only closes this view, and any other button opens the player controls. You can turn it off in **Settings → Playback → Show title and overview when paused**.

## Overview and cast during playback

In **More → Overview and cast** on the player controls, you can read the overview of this episode and see photos of the actors with the names of their characters, without leaving the video. Select a person to list their other titles in your library, and press one to read its overview. Back takes you back one level at a time. The video keeps playing throughout.

## Clock during playback

When you open the player controls, the top right corner shows the time now and when the video ends. In **Settings → Playback → Clock during playback**, you can also show the time while the controls are hidden: **On the hour** shows it for 10 seconds at every full hour, and **Always** keeps a small see-through clock in the top right corner. It is off by default.

## Headset buttons and voice assistants

During playback, Koi tells the TV system the title and the position. The play buttons on Bluetooth headsets and keyboards, "pause" and "fast forward" for a voice assistant, and the TV remote on your phone can then all control playback. When you watch together, the whole group follows.
