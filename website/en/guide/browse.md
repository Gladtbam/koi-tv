# Browse and search

![Show page with the resume button and the episodes](/screenshots/en/series.jpg)

## Card menu

Hold OK on a card on the home page, in a library or in search results, or on an episode on a series page, to open a menu on the right:

- Resume from where you left off, or play from the start. You can also [play without saving progress](./playback.md#play-without-saving-progress)
- Mark as watched or unwatched. On the card of a series, this marks every episode
- Mark this and all earlier episodes as watched. This is useful for a series you started somewhere else and continue in Koi. Earlier seasons count too, specials don't
- Add to or remove from favorites
- Go to the series an episode belongs to
- **Stop listing this show**: only on cards in **Next up**. For a series you gave up after a few episodes. The home page no longer lists its next episode. If you watch the series again later, also on a phone, it comes back by itself. If you removed it by mistake, list it again in **Settings → Interface → Home and sidebar → Shows no longer listed**. This is remembered only on this TV and separately for each account
- Remove from **Continue watching**. On Emby the title is only no longer listed, and its progress is kept. Jellyfin has no such feature, so the progress is cleared as well, and the menu says so

## Play with the Play button

If your remote has a Play button, press it on the card of a movie, episode or series to continue from where you stopped, without opening the details page. For a series or a season, the next episode to watch is played, or the first one if you haven't started. If Koi can't tell which episode that is, the details page opens. On a details page, the button does the same as **Play**. It doesn't work on search results from other servers.

## Looping rows

At the right end of a row of posters, episodes, cast members or buttons, press Right again to go back to the first one. At the left end, press Left again to go to the last one. The player controls work the same way.

The home page, libraries and the search page have a side bar on the left, so Left opens it there. If you hold the button, the row stops at the end. Release it and press again to go around.

## Back to the top

When you have scrolled more than one screen down on the home page or in a library, Back first returns to the top. Press it again to leave. The same goes for a library where you jumped to a later letter or year. If you haven't scrolled far, Back leaves right away.

## Hold Back to go to the home page

After opening one page after another, such as from a movie to an actor to another movie, hold Back to go straight to the home page. If a panel is open, close it first. This doesn't apply during playback.

## Mark for new titles

In **Next up** and **Recently added** on the home page, movies and series added since you last opened Koi have **New** in the corner of the card. The mark disappears after you watch the title, or after three days. It is worked out separately for each account, and nothing is marked the first time you use Koi.

## What you have watched

Cards in **Continue watching** show how much is left, such as “25 min left”. If the server doesn't know the length, nothing is shown. When several episodes of one series are half watched, only the one you watched last is listed. Once you finish or remove it, the next one is listed.

Movies and series you have finished have **Watched** in the top right corner of the poster. Series you haven't finished show the number of episodes left in the same place.

Posters of series that are still running show the number of episodes so far, such as “12 episodes so far”, instead of the year. Specials are counted too. Ended series still show the year, and so do running ones when the library is sorted by year.

## Continue from another device

When the same account is playing something on a phone, a computer or another TV, the top right corner of the home page shows the title, the name of the device and the current position. Press Up from the first row to move to it, then press OK. The TV continues from that position, and the other device stops. Up to two devices are shown.

If the other device doesn't support remote control, Koi can't stop it, and you have to stop it there yourself. On a phone, playback has to be in the Jellyfin or Emby app or web page, connected to the same server.

## See all

On the home page, **Favorites** and the **Recently added** rows of movie and TV libraries list only the first titles. **See all** at the end of the row opens the full list:

- **Favorites**: movies, shows, episodes, videos and collections from every library in one list. You can sort it, or show only what you haven't watched. With fewer than 24 favorites, the home page already lists them all, so there is no **See all**.
- **Recently added**: the whole library, newest first.

## Filter and sort

At the top right of a library you find **Sort by** and **Filter**:

- **Sort by**: name, date added (in series libraries this is **Recently updated**, by when new episodes were added), year, rating or last played. Movie libraries can also be sorted by length, shortest first. The length is then shown below each poster, and movies whose length the server doesn't know come first. When series are sorted by **Last played**, only episodes you finished count.
  Select the sort order you are using again to reverse it, such as oldest first when sorting by year. The option shows which end comes first. When the order is reversed, titles with no rating, no year or never played come first.
- **Filter**: watched status, favorites, genre, year, tag, studio, parental rating, show status (series libraries), subtitles (with or without), audio language and resolution (4K only). You can use several at once, and **Clear filters** shows everything again. For genre, studio and tag you can pick several values, and titles that match any one of them are listed, for example "Suspense" or "Mystery". A filter isn't listed if the server has no information for it. For example, a library without any tags has no **Tag**. Series libraries on Emby can't be filtered by 4K, subtitles and audio language, because this information is stored only for episodes. Jellyfin needs version 12 or later to filter by audio language. Audio tracks without a language aren't found.

Each library, collection and folder remembers the sorting and filters you chose last and uses them the next time you open it, separately for each account. While a filter is on, there is also a **Clear filters** button next to it. Press it once to show everything again. Lists opened from a genre, studio or tag on a details page are not remembered and always start with the defaults.

If the server has a description for a collection, it is shown below the title, two lines at most. When it is longer, move up to it and press OK to read all of it in a panel on the right.

After you choose a year, an **Until year** row appears below it. You can stay with that single year or choose a span, for example 2010 to 2019, or **Since 2020**, which also includes titles released later.

With a single year in a series library, you can also choose the premiere quarter (Jan–Mar, Apr–Jun, Jul–Sep or Oct–Dec), for example new anime from Oct–Dec 2025. Some series start a few days early, so each quarter begins around the 21st of the month before.

After you choose filters or sorting, **Add to home** appears to the right of the title. Press it to turn this selection into a row on the home page, for example "anime from January 2026, not finished, by rating". Its content follows the server. You can add several rows with different filters for the same library, and rename the rows in **Settings → Interface → Home and sidebar**.

When there are many options (studios, for example), press Left or Right to move 10 rows at a time. When a library is sorted by name, you can jump to a first letter on the right. When it is sorted by year, the years are listed there. Hold Up or Down to get to a year quickly, then press OK to jump to it.

## Folders

Turn on **Folders** to the right of the title of a movie or series library to go through the folders on your server one level at a time, folders first, instead of seeing the whole library as one wall of posters. This suits libraries you have sorted into folders yourself. Select it again to go back. Each library remembers its own choice. In this view only the current folder is listed, you can filter by watched status and favorites only, and it can't be added to the home page.

## View: posters, landscape pictures or a list

**View**, to the right of the library title, offers three layouts:

- **Posters**: the default poster wall.
- **Landscape pictures**: wide pictures, most of them with the title on them. If a title has none, Koi uses a backdrop, or the poster cropped to fit. Home video libraries always use landscape pictures and have no poster option.
- **List**: one title per line, with the poster on the left and the year, rating, number of episodes and two lines of the overview on the right, so you can choose something without opening each details page.

This is remembered for each library and separately for each account. Lists opened from a library's categories follow that library, and lists of similar titles opened from a details page have their own setting.

### Group movies by collection

In a movie library there is one more switch at the bottom of **View**. When it is on, movies in the same collection show up as one card; press it to open the collection and choose a movie. Movies without a collection are listed as usual. Sorting and filters still work, and the number below the title counts the grouped cards. Movies are not grouped while you browse by folder. Until you choose, the server's own setting applies: if the server is set to group movies into collections, the switch is usually shown as on, and you can turn it off here. If none of the first movies belongs to a collection, it looks off; press it twice to turn grouping off. The rows on the home page and the lists you open from them are never grouped, so that new movies stay visible.

## Browse similar titles

At the bottom of the details page of a movie or series there is a row called **Genres, studios & tags**. Press one of them to list all movies and series of that kind on the server. You can also sort them and filter them by watched status and favorites. For a kind you watch often, press **Add to home** in the top right corner to make it a row on the home page.

## Genres and studios

**Categories** at the top right of movie and series libraries lists all genres and studios in that library and how many titles each has. You can sort them by count or name. Choose one to list only its titles in this library. You can sort and filter them further, or press **Add to home** to make them a row on the home page.

## Calendar

**Calendar** at the top right of a series library has two lists. Switch between them at the top right of the page:

- **Weekly** lists the series that are currently airing by day of the week, starting with today. Below each poster you see the newest episode in your library and the day it aired. The days are worked out from the air dates of the last few episodes. Series that have ended, or that had no new episode for more than three weeks, aren't listed. Daily shows appear on every day, and a single episode that airs early or late makes no difference.
- **Upcoming** lists the episodes that air in the next 30 days, by date.

In **Upcoming**, those marked **In library** can be watched already, and selecting one opens the episode. Selecting one that hasn't aired yet opens its series page. The dates come from the server's metadata. If the server has no information about a series' unaired episodes, they aren't listed here either.

## Search

The search page has a keyboard with letters and digits on the left. Choose keys with the arrow buttons, and results appear on the right as you type. Chinese titles of movies and series can be found by their pinyin initials or full pinyin, for example "ygrj" or "yiguo" for 异国日记. You don't have to finish the full pinyin. A character with several readings may be listed under another one. Systems older than Android 10 only support initials. To type Chinese characters, move to the search box above the keyboard and press OK to open the system keyboard. The number buttons on the remote and an external keyboard can type directly.

You can also find people such as actors and directors. They are listed in a row of their own, and selecting one opens that person's page.

Genres, studios and tags can be found too: type "drama" or the name of a studio, for example. They have their own row, which says what each one is, and selecting one lists all of its titles. Koi reads the list of names from the server when you open the search page. If the server is very slow, this row may only appear when you search again.

While the search box is empty, a QR code is shown on the right. Scan it with a phone on the same local network (or open the address next to it in a browser) to type on your phone. Results appear on the TV as you type. The web page stops working when you leave the search page, and you can go on using it when you come back.

**Search** to the right of a library's title finds only what is in that library. Other libraries, other servers and people are left out, and genres, studios and tags list only the titles in this library.

If you are signed in to several servers, Koi searches all of them. Results from other servers come last, and each row shows the server's name. When you select one, Koi switches to the account on that server and opens it. Accounts with a PIN are left out. If you have several accounts on the same server, only the current one is searched.

## Watch history

**History** in the sidebar lists the movies and episodes the current account has watched or started, by day, most recent first. The list comes from the server, so what you watched on a phone or on the web is included. Press OK to open the details. Hold OK to open a menu where you can play from the start or mark as unwatched, which removes the title from the list. Titles you opened and left almost right away aren't listed.

## Titles and logos

In **Settings → Interface → Titles** you choose whether cards and details pages show the localized title (default), the original title or both. Titles without an original title still show the localized one. When both are shown, the original title is on the second line of the card, and episode cards show only the localized title. Sorting and the letter index still use the names on the server, and search finds both localized and original titles. All accounts share this setting.

If the server has a logo for a movie or series, its details page, the screen saver, and the control bar and pause screen during playback show it instead of the title in large text, with the title in small text below. Episodes use the logo of their series. If there is no logo, or its colors are too close to the background of the theme to be readable, the title is shown as text.

When you stay on a card, a title that doesn't fit below it scrolls once. It doesn't scroll when [animations](./appearance.md#animations-and-background-pictures) are off.

## File details

The details pages of movies and episodes show the selected audio track and subtitles. If the title only contains the name of a release group or an audio format, the language comes first, such as "Simplified Chinese · VCB-Studio".

The details pages of movies and episodes also have **File details**. It lists the container, size and bitrate of each version and the specifications of its video, audio and subtitles.

## How much is left to watch

Below the year and rating, a series page shows how many episodes you haven't watched and roughly how long they take, for example **6 episodes left to watch, about 2 h 20 min**. For an episode you are partway through, only the remaining time counts. With several seasons, it is about the selected season and changes when you select another one. If other seasons have unwatched episodes too, the number left in the whole series follows. Specials listed within a season count toward that season. The separate specials season is not part of the number for the whole series.

## When it ends and when you last watched it

Below the rating, the details page of a movie or episode shows when it would end if you started now, for example **Ends at 10:41 PM if you start now**. For something you have started, only the remaining part counts. A series page shows the time for the episode on the main button. If you have watched the title before, the date is shown too. Times use the system's 12-hour or 24-hour format and update every minute. They are left out when the server doesn't know the length and for movies split into several files.

## Overview of each season

When you move to a season, the overview above changes to the one for that season. When you move to an episode, it shows the one for that episode. If the server has no overview for the season, the one for the whole series is shown.

## Read the full overview

A details page shows up to 4 lines of the overview. When there is more, move up to it and press OK: the full text opens on the right, and the up and down buttons scroll it. On a series page, it has the overview of the whole series, then the one for the selected season. Biographies on people's pages work the same way.

## Seasons with many episodes

When a season has more than 30 episodes, there is a row of ranges above them (for example 1–30, 31–60). Select one to jump to that part. You can also choose **Episode number**, or press the number buttons on the remote while on an episode, and enter the number to jump to. When you open a series page, it starts at the episode you should watch next.

## Missing episodes

When you turn on **Settings → Interface → Show missing episodes**, series pages also list episodes that have no file on the server, marked **Missing**, and episodes that haven't aired, marked **Not aired yet**. Neither can be played. Off by default. The information comes from the server's metadata. If the server has no record of these episodes, they aren't shown.

## Watch a series again

When you have finished a series, its details page has **Rewatch**. It starts from the first episode, and after each episode **Next up** on the home page lists the next one. The watched marks and dates on the server don't change. Which series you are rewatching is remembered only on this TV, and your phone doesn't show it. When you have watched everything again or press **Stop rewatching**, everything is as it was before. Specials don't count.

## Pages update by themselves

When you mark something as watched or as a favorite on your phone, or when new titles are added on the server, the page open on the TV updates by itself and the focus stays where it is. Pages don't update during playback. They update after you leave it.

## Delete titles from the server

If your account is allowed to delete media on the server, the details pages of movies, episodes and videos also have a **Delete** button. It deletes the files on the server. Nobody can watch them anymore, and they can't be recovered, so you have to confirm twice. The focus starts on **Cancel** each time, so pressing OK repeatedly doesn't delete anything.

- **Emby**: the first confirmation lists the files and folders that will be deleted.
- **Jellyfin**: the server doesn't provide this list. For an episode, only its own file and the subtitles and images of the same name are deleted. If a movie has its own folder, the whole folder is deleted, including any other versions, subtitles and extras in it.

If you don't see the **Delete** button, allow this account to delete media in the server's user settings. If you see **Not deleted**, the server most likely has no write permission for the files.

## Scan libraries and refresh metadata

Available when your account is a server administrator:

- **Scan libraries**: in **Settings → Accounts**. The server looks for new, changed and deleted files. The scan runs on the server, and you can go on using the TV.
- **Refresh metadata**: on details pages. The server gets the information about this title again. **Add missing metadata** doesn't change what is already there. **Replace all metadata** overwrites changes made by hand and can't be undone, so you have to confirm once more. Neither changes existing images.

## Exit Koi

When you press Back on the home page or on the page where you choose an account, Koi asks first. Press OK to exit, or Back again to stay.
