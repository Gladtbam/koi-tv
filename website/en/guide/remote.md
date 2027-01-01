# Phone remote and casting

While Koi is open, it stays connected to the server, and the Jellyfin or Emby app on your phone (or the web page) can use it as a playback device:

1. Open Koi on the TV. Any page will do.
2. In the phone app, choose to cast or to play on another device, and pick Koi from the list of devices.
3. Choose a video, and it starts playing on the TV.

From the phone you can play, pause, seek, go to the previous or next episode, change the audio track and subtitles, stop, and send a message to the TV.

The list of devices shows the device name from the TV's system. If you can't tell several TVs of the same model apart, give each a name such as "Living room" in **Settings → Accounts → TV name**. The server's list of devices and DLNA casting use it too. Leave it empty to go back to the system's name.

If you send several titles at once, they all play in order, and **Previous in queue** and **Next in queue** on the player controls switch between them. Titles that can't be played are skipped. If you choose to play something next or add it to the play queue on the phone during playback, it is added after the others. If you send only one episode, Jellyfin may add the episodes that follow it. With **Auto-play next episode** off, playback stops after the one you sent.

## Use your phone to control all of Koi

If the remote isn't at hand or its batteries are empty, you can control all of Koi from the remote control page in the phone app or on the web. It works the same while browsing, during playback and in dialogs:

- **Arrows, OK and Back**: the same as on the remote. Buttons you have changed for the remote are changed here too.
- **Menu**: the same as holding OK. It opens the menu on a card, and the player controls during playback.
- **Home, Search and Settings**: open that page directly. If something is playing, it stops first. With the settings lock on, you have to enter the PIN with the TV's remote before the settings open.
- **Text**: type it on the phone and send it, and it goes into the text field on the TV, replacing what was there. If the page has no text field, Koi opens the search page and searches for the text.

When you sign in for the first time or choose who is watching, Koi isn't connected to the server yet, so you need the remote. While the child lock is on, the arrows on the phone do nothing either. For 5 minutes after you press a button on the phone, the TV doesn't start the screen saver.

The remote control page differs from app to app. A button that isn't shown can't be used.

For safety, there are two limits:

- Koi only accepts these actions from **the same account** that is signed in on the TV. Server administrators and other accounts that are allowed to control other people's devices can still cast videos, pause and seek, but they can't control the interface.
- Some things only work with the TV's remote: signing in, approving Quick Connect, changing server addresses and request headers, confirming a certificate, deleting titles, entering a PIN, and confirming that you want to sign out, restore the default settings or clear the settings on the server. On those pages, only Home, Search and Settings on the phone respond.

## When Koi is connected

Koi disconnects from the server 30 seconds after it leaves the foreground, and your phone then no longer lists it. It connects again when you return to Koi.

## Receive DLNA casts

With **Settings → Playback → Receive DLNA casts** on, phone apps that support DLNA casting can find this TV on the same local network while Koi is open, and send videos to it. It is off by default.

- The TV reads the video directly from the address the phone gives it, and libass renders the subtitles as usual. If subtitles in the video aren't shown by default, choose them in the subtitle panel.
- You can pause, seek and stop on the phone. The remote works as usual, and pressing Back twice ends playback.
- Any device on the same local network can cast, without pairing. Koi only connects to http and https addresses and never sends your account along.
- Some apps only support their own casting protocol, or use video addresses that only the phone can reach. Casting doesn't work with those.
