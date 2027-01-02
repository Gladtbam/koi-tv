# Koi Privacy Policy

Effective date: January 1, 2027

Koi is a free, open-source Android TV player maintained by an individual developer. The source code is at https://github.com/Gladtbam/koi-tv. Koi needs no account, shows no ads, and never sells or shares any data. This policy explains what Koi stores on your TV, what it connects to, and what the optional error reports send.

## Data stored on your TV

- The addresses of the servers you sign in to (including any extra local or remote addresses you add, the speed measured for each address, and the MAC address used to wake the server), your user names, where your profile pictures are on the server, and the access tokens the servers give Koi. Koi does not store the passwords of your accounts. All of this is deleted when you sign out. If a sign-in expires, its token is deleted right away and the server's addresses are kept so that you can sign in again.
- Server certificates you chose to trust (usually self-signed): only the certificate's fingerprint and the server's host name and port. Deleted the next time you open Koi once no account uses that address.
- The names you give your accounts and the order they are listed in: only shown on this TV and never sent to the server. Deleted when you sign out of the account; kept if a sign-in expires, so you can sign in again.
- The name you give this TV: used instead of the name in the TV's system when Koi connects to a server or receives DLNA casts. It is not exported or synced to other TVs.
- Any PIN you set for an account or the settings lock: only a salted hash is stored, never the PIN itself, and it is never sent to the server. An account's PIN is deleted when you sign out of it or sign in to it again, the settings lock's when you sign out of the last account.
- Playback settings, remote key settings and subtitle timing, including which external subtitles you no longer want alignment prompts for; the names of Bluetooth and USB audio devices you adjusted audio sync for; the audio and subtitle tracks, subtitle drift correction, version, picture size, volume boost, left or right channel and video decoding remembered for each series; the home and sidebar layout of each account, and the sorting, filters and view (posters, landscape pictures or list, and whether movies are grouped by collection) last used in each library.
- The posters and other images Koi has shown, kept as a cache. You can clear it in Settings → About → Storage.
- Up to 10 recent searches for each account. You can clear them on the search page, and they are deleted when you sign out of the account.
- Watch progress that could not be reported while the server was unreachable: sent and deleted automatically once it can be reached again, kept for at most 30 days, and deleted when you sign out.
- Imported fonts and downloaded font packs; the names of fonts that were missing during playback and the titles they appeared in, so you can choose a replacement in settings. This list is kept per account and deleted when you sign out.
- Subtitle files you add to a video from a phone or computer: stored only on the TV and never sent to the server. You can delete them one by one in the subtitle panel, or all at once in Settings → About → Storage.
- Custom request headers you add for a server: sent only to that server and never shown again in the interface. Deleted once no account uses the server; kept if a sign-in expires, so you can sign in again.
- The address, user name and password of the proxy you set for a server: the user name and password are sent only to that proxy, and the password is never shown again in the interface. Deleted and kept on the same terms as custom request headers.
- When each account last opened Koi the past few times, and when the newest item in the library at that time was added: used to mark newly added titles, and deleted when you sign out of the account.
- The loudness measured for each series or movie while "Volume leveling" is on: deleted when you sign out of the account.
- Data describing sound while "Recognize intros and credits" is on: each series' intros and credits, and the first 12 and last 8 minutes of the episode of each series you watched last. It is stored only on the TV, can't be turned back into sound, and is deleted when you sign out of the account or when the system clears the cache.
- The series each account is rewatching, and the ones no longer listed in Next up: deleted when you sign out of the account.
- Video downloaded ahead during playback when "Buffer to storage" is on: off by default. It only takes up storage (built-in, or the USB drive or memory card you choose) while that video is playing and is removed as soon as you leave playback. If you unplug the drive or card or the power goes out during playback, what is left on it is removed the next time it is used for buffering, or when you open Koi's Playback settings with it connected.
- Screenshots you take during playback: deleted automatically after 7 days. You can also delete them in Settings → About, under Screenshots or Storage.
- The kinds of video that software decoding on this device couldn't keep up with.
- Update settings: whether to check for updates automatically and whether to receive test builds, the time of the last check, any skipped version, and the download mirror and encrypted DNS addresses if you entered them. A downloaded update package is deleted when you cancel the update or the next time you open Koi.

Except for settings sync, described below, this data stays on your TV. It is excluded from system cloud backup and never sent to the developer. It is deleted when you uninstall Koi or clear its data.

## Settings sync

If you turn on "Sync settings", your playback settings, subtitle style, remote keys, home and sidebar layout, font substitution rules, theme, screen saver, poster size and title display are also stored on your Jellyfin or Emby server under your account, so that other TVs signed in to that account can use them. This is off by default. Passwords, tokens, PINs, server addresses and search history are never included. "Clear settings on the server" deletes the copy; signing out or uninstalling Koi does not.

## What Koi connects to

- Your own Jellyfin or Emby servers: signing in, browsing, playback, progress reports, speed tests, phone remote control and watching together all happen between your TV and your server. The developer can't see any of it. When Koi connects to a server, it sends this TV's name, an ID that tells your devices apart, and the Koi version. The server uses them to list the devices you are signed in on, and may write them to its own log. Text you type on the remote control page of a phone app also travels through your server to the TV; Koi doesn't store it separately. While the home page is showing, Koi asks the server what your account is playing on other devices; this isn't saved. When you open "Continue on another device", Koi asks the server which other devices your account has open. When you pick one, the server has it continue from the current position. The list of devices isn't saved. If you are signed in to more than one server, your search text is sent to each of them (accounts with a PIN are left out). When you join a watch-together group, the other people in the group can see your user name and what the group is playing.
- Your local network: the sign-in page sends a broadcast to find Jellyfin and Emby servers nearby. If you only entered an internet address for your server, Koi also sends this broadcast after it opens or when you come back to it, to see whether the server is on your local network too. It then asks the addresses it finds which server they are, without sending your account, tokens or custom request headers. If you entered your server's MAC address, Koi broadcasts it on your local network when it opens to wake the server. While the "Sign in with your phone" page is open, Koi runs a sign-in form on your local network. What you enter there travels from your phone to the TV unencrypted, and Koi uses the password only to sign in to your server and doesn't store it. While the search page is open, Koi runs a web page on your local network where you can type a search on your phone; it stops when you leave the search page. When you choose "Type on your phone" on a page with text fields in settings or while signing in, Koi runs a web page on your local network. What you enter there, which may include header values and a proxy password, travels to the TV unencrypted and takes effect only after you save it on the TV. Apart from subtitle keywords, the page doesn't show what is already filled in on the TV. It stops when you close the panel. While the Subtitle fonts page, the Export and import settings page or the panel for adding subtitles from your phone is open, Koi runs a web page on your local network for uploading fonts or subtitles, or for downloading and uploading a settings file; it stops when you leave the page or panel. While the panel for viewing screenshots on your phone is open during playback, phones on your local network can view the screenshots at the address it shows; this stops when you close the panel. An exported settings file contains your TV's model and hashes of your account identifiers (used to match home layouts to accounts), the names and filters of the rows you added to the home page (genres, studios, tags, collections and so on), the name of the library shown when Koi opens, the IDs of the libraries on the home page and in the sidebar, your subtitle keywords, the names of the fonts chosen for text subtitles and in your substitution rules, and the names of Bluetooth and USB audio devices you adjusted audio sync for. It contains no user names, server addresses, tokens, PINs, searches or titles you have played.
- DLNA casting: off by default. When you turn it on in settings, Koi announces this TV's name on your local network while it is open, so other devices can find it and cast videos to it. It also announces the Koi and Android versions and a random ID that Koi creates for this TV and uses only for casting. While something is cast, and for up to 5 minutes after it stops, other devices on your local network can ask the TV for the video's title and address. When something is cast, Koi connects to the video address given by the phone, which may be on your local network or on the internet. Koi never sends it your account, tokens or custom request headers, and doesn't keep a record of what was cast.
- GitHub (update checks): when you open Koi, at most once a day, Koi reads the latest version information from api.github.com. It also does so when you press Check for updates in Settings → About. With Receive test builds turned on, it reads the information for test builds instead. You can turn off Check for updates automatically in Settings → About. These requests carry no account, server or watch history, but GitHub sees your IP address, and GitHub's privacy statement applies.
- GitHub (downloads): updating Koi downloads the package from GitHub; downloading a font pack in settings downloads Noto fonts from raw.githubusercontent.com. GitHub sees your IP address here too.
- Download mirror: not used by default. If you enter a mirror address in settings, Koi checks for updates and downloads through that mirror when GitHub is unreachable, refuses the request or is very slow; later requests then go to the mirror first until you close Koi. Koi also connects to it once when you save the address. The mirror sees your IP address and what is requested, which includes the installed version if you receive test builds or have one installed. It receives no account, server or watch history.
- Encrypted DNS: not used by default. If you enter an address, that service looks up the domain names Koi connects to, including your server's, except for names on your local network. When you save the address, Koi tries it once with example.com. The service sees your IP address and those domain names, but not what is sent.
- The TV system: during playback, Koi tells the TV system the title, episode number, duration and progress so that headset buttons, voice assistants and the TV remote on your phone can control playback. The system and apps with the relevant permission can see this information. It does not include the server address.
- Voice search uses the system's voice input, handled by the system (for example Google). Koi only receives the recognized text.
- On Jellyfin, if you press Upload diagnostic report in playback info, the report is written to your own server's log.

## Error reports

Error reports help the developer find and fix problems. Only the standard build has this feature, and it is off by default. You can turn it on in the welcome page shown the first time you open Koi, and you can change your choice at any time in Settings → About → Error reports.

When on, Koi sends a report when:

- Koi crashes (including crashes in native libraries such as subtitle rendering and audio or video decoding) or stops responding.
- There is a playback problem: direct play fails to decode and the server transcodes instead, software decoding can't keep up, playback stops with an error (except network and file read errors), or ASS subtitles can't render in time and their quality is lowered.

A report includes:

- Where the error happened and the call stack, plus the app's last few state changes before it, such as opening the player or moving to the background.
- The Koi version and package type; the device manufacturer and model, Android version, and device details such as memory, storage, screen, processor, battery, network connection type, time zone and system language.
- For playback problems: the video and audio codecs, resolution, frame rate, bit depth, HDR type, channels, the decoders used, how the video was played (direct play or server transcoding), and the subtitle format and how it rendered.

A report does not include titles, file paths, server addresses, user names, passwords or tokens. URLs, host names, IP addresses, tokens, media file paths and the part of the install folder's name that differs for every installation are removed from error messages before sending. Reports contain no identifier for you or your device, and Koi does not track how often or how long you use it.

Reports go to a GlitchTip server run by the developer. Only the developer can see them, they are used only to fix problems, and they are deleted automatically after 90 days. The receiving server sees your IP address when Koi connects; Koi does not put it in the report. Koi sends reports with Sentry's open-source SDK (MIT license); reports are not sent to Sentry the company.

When error reports are off, Koi sends nothing. If Koi crashes, the error is recorded only on your TV, and the next time you open Koi it asks whether to send that one report; if you don't, it is deleted. Turning error reports off also deletes any reports on the TV that haven't been sent yet.

## No-telemetry build

The no-telemetry package (its file name contains no-telemetry) has no error reporting and sends nothing to the developer. Everything else is the same as the standard build.

## Deleting a sent report

Reports contain nothing that identifies you, so the developer usually can't tell which report is yours. If you want one deleted, open a GitHub issue with the approximate time and your device model, and the developer will try to find and delete it.

## Changes to this policy

Changes to this policy are published in the GitHub repository. If error reports are going to send anything new, Koi will ask you again in the app.

## Contact

For any questions, please open an issue at https://github.com/Gladtbam/koi-tv/issues.
