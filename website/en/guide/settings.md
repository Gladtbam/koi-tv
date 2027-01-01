# Managing settings

![Settings home page](/screenshots/en/settings.jpg)

## Search settings

In **Search settings** on the first page of settings, type a few letters to list matching settings. Press OK to go straight to one, and Back to return to the results. You can type words from the name or the description. When the interface is in Chinese, you can also type pinyin initials or the full pinyin of the name, for example "yjms" or "yejian" for 夜间模式 (night mode).

## Type on your phone

Wherever you fill something in and save it in settings, there is a **Type on your phone** button: server addresses, the proxy, encrypted DNS, custom request headers, waking the server, the download mirror, subtitle keywords, and the names of the TV, accounts and home page rows. Choose it, scan the QR code with a phone on the same local network, type on the web page and send. The text is filled in on the TV, and takes effect only after you check it and choose **Save** or **Add**. The pages for request headers and the proxy while adding a server work the same way.

- The web page only works while the panel is open, and closes after it receives something once.
- The page doesn't show what is already filled in on the TV, except for subtitle keywords. Fields you leave blank stay as they are.
- Anyone on the same local network can open the page. If you didn't enter what is filled in, don't save it.
- What you send from your phone to the TV isn't encrypted. Only enter header values and proxy passwords this way on your own network.

## Restore default settings

In **Settings → About → Restore default settings** you can restore one category (**Interface**, **Playback**, **Audio**, **Subtitles** or **Remote**) or **Everything**. Koi asks you to confirm first, and you can only confirm with the TV's remote, not with a phone remote.

- Accounts, PINs, server addresses, the name you gave the TV, imported fonts, the interface language, rows you added to the home page and your watch history don't change. Neither do the audio track and subtitles remembered for each series.
- The home page and sidebar are restored only for the current account.
- If settings are synced, your other TVs change too.

## Export and import settings

When you get a new TV or reinstall Koi, you can take your settings with you:

1. On the old TV, open **Settings → About → Export and import settings**. Scan the QR code with a phone on the same local network, or open the address shown on a computer, and download the settings file.
2. On the new TV, sign in to the accounts you want to use, open the same page, and choose the file on the web page to import it.

The file contains playback settings, the text subtitle style, remote keys, the home page and sidebar layout, font substitution rules, the theme, the screen saver, how titles are shown, and the poster and interface size. Importing replaces these settings on the TV. Settings missing from a file exported by v0.30 or earlier may go back to their defaults. The file never contains accounts, server addresses, PINs, imported font files or subtitles added from a phone. Fonts have to be uploaded separately.

- The home page and sidebar layout belongs to an account. If an account isn't signed in on the new TV, its layout isn't imported. Sign in to it and import the file again.
- Settings that depend on the device are only imported between TVs of the same model. On a different model, the new TV keeps its own: quality, refresh rate and resolution switching, HDR, buffering, subtitle render resolution, sound output (passthrough, AC-3, number of channels, audio sync, night mode and dialogue boost) and decoding records.
- **Receive DLNA casts** has to be turned on separately on each TV, and each TV keeps its own name.

## Sync settings between TVs

If several TVs at home are signed in to the same account, turn on **Settings → Accounts → Sync settings** on each of them. Playback settings, subtitle style, remote keys, home page and sidebar layout, font substitution rules, theme, screen saver, how titles are shown and poster size then stay the same everywhere. When you change something on one TV, the others follow. Off by default.

- The settings are stored on the server under this account, and the server administrator can see them. They don't include passwords, tokens, PINs, server addresses or search history.
- Settings that depend on the device are not synced, and each TV uses its own. Examples are quality, picture, sound output, buffer size, interface size and casting.
- If the server already has settings when you turn this on, Koi asks whether to keep the server's or this TV's.
- Settings don't change while something is playing. They change after you leave playback.
- **Clear settings on the server** deletes the copy on the server and turns off sync on every TV. The settings on the TVs are kept.

## Storage

**Settings → About → Storage** lists the space Koi uses and the free space on the TV. You can clear the image cache, imported fonts, downloaded font packs, fallback fonts synced from Jellyfin, subtitles added from a phone, and screenshots separately: select one and press OK twice. Images are downloaded again as you browse, and fallback fonts are synced again the next time Koi opens. You can download font packs again in **Settings → Subtitles → Subtitle fonts**. Imported fonts and subtitles added from a phone have to be uploaded again after you clear them. You can also view and delete screenshots one by one in **Settings → About → Screenshots**.
