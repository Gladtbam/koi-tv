# Subtitles

![The subtitle panel during playback](/screenshots/en/subtitles.jpg)

Choose subtitles or turn them off in the **Subtitles** panel on the player controls. Koi remembers your choice for each series and selects it the next time you play that series. If the server has no suitable subtitles, you can [add them from a phone](#add-subtitles-from-a-phone). If your account is allowed to manage subtitles, you can also search online in the panel, and the server downloads them. If a video has no subtitles at all, the details page and the panel show **None**.

For what happens when a font is missing, see [Subtitle fonts](./fonts.md).

## Preferred languages

Choose them in **Settings → Audio → Preferred audio language** and **Settings → Subtitles → Preferred subtitle language**, for example Japanese audio and Simplified Chinese subtitles. Koi uses that language when the video has it, and otherwise goes by the server's choice. What you picked for a particular series takes priority. For subtitles you can also choose **No subtitles**, or turn on **Hide subtitles in other languages**.

In the lists of subtitles and audio tracks, your preferred language comes first, followed by the app language (and, for audio, the languages you understand). The rest keep the order of the file, so you don't have to scroll through dozens of subtitles.

## Languages you understand

After you choose languages in **Settings → Subtitles → Languages you understand**, audio in those languages only gets forced subtitles (the kind that translate foreign dialogue and signs), or none if there are no forced ones. Audio in other languages gets subtitles as usual. Subtitles you picked for a particular series take priority.

## Subtitle keywords

When there are several subtitles in the same language, Koi prefers the ones with these words in the title. Enter them in **Settings → Subtitles → Subtitle keywords**, for example "Full, Dialogue" or the name of a fansub group. Separate words with commas; earlier ones come first. If you haven't set a preferred language, the keywords apply within the language the server chose. Subtitles you picked for a particular series still take priority.

## Add subtitles from a phone

Choose this in the subtitle panel and the TV shows a local network address. Scan the QR code with a phone, or open the address in a browser on a computer, and upload ASS, SSA, SRT, VTT or SUP subtitles. The video that is playing switches to them. The subtitles are stored only on the TV and aren't sent to the server. They are still there the next time you play this episode. Delete them one by one in the subtitle panel, or all at once in **Settings → About → Storage**.

## Subtitle timing

Adjust it in the subtitle panel: Left for earlier, Right for later, OK to reset. It is remembered for each file.

## Subtitles when playback starts in the middle

When you resume or jump far ahead or back while a line of subtitles is on screen, Koi reads that line separately, so you don't have to wait for the next one. This works for ASS, SRT and image subtitles inside MKV files. The line is read at the same time as the picture, so playback doesn't start any later. In some files the index doesn't say where the subtitles are; there, subtitles still start with the next line.

## Align external subtitles

If the video also has subtitles of its own, Koi compares the times of the two after a few minutes of playback. If the external subtitles are 0.4 seconds or more early or late, a hint in the lower right corner tells you by how much. Press OK to fix it, or Back to stop hints for this subtitle, also the next time you play it. There is no hint if you have adjusted the subtitle timing yourself. Only this external subtitle is adjusted, remembered for each file, and other subtitles don't change. There is no hint if the video has no subtitles of its own, if the two don't match each other, or if two subtitles are showing. You can turn this off in **Settings → Subtitles → Offer to align external subtitles**. It is on by default.

## Subtitles that drift further and further

When the subtitles were made for a different frame rate than the video, they match at the start and then drift further and further. Correct them at two spots in the subtitle panel. First use **Subtitle timing** to get the subtitles in sync here, and press OK on **Fix growing drift**. Play on for at least 5 minutes, get them in sync again, and press OK again. Koi works out how much too fast or slow they are and applies it to the whole episode. It is remembered for the series, so you don't need to do it again for other episodes. After the correction, **Subtitle timing** means the time at the start of the video. Press OK once more to turn the correction off.

## Second subtitles

Choose a second subtitle in the subtitle panel to show two at the same time, for example Japanese and Chinese. The second one can also be PGS or another image subtitle. Set where it goes in **Settings → Subtitles → Second subtitle position**: **Original position** (moved above the first one when they would overlap), **Above the first**, **Below the first** or **Top of the screen**. ASS subtitles keep their own style and only move up or down. **Subtitle timing** applies to both. An external subtitle that has been aligned is counted separately, so adjusting it leaves the other one as it is.

## Subtitle size and brightness

Adjust them in the subtitle panel. Left and Right change the value by 10%, and OK resets it. Size goes from 50% to 200% and only applies to dialogue in ASS subtitles. Signs, notes and other text placed at a spot in the picture keep their size, so that they stay lined up. PGS, VobSub and other image subtitles have their own setting, **Image subtitle size**, from 50% to 150%. They are pictures, so they look softer the larger you make them, and signs change size too. For SRT and other text subtitles, change the size in **Settings → Subtitles → Text subtitle style**. Brightness goes down to 20%. Lower it when white text is too bright in HDR videos. Koi remembers the brightness for HDR videos and for other videos separately, and switches between them by itself. HDR videos that are converted to SDR use the one for other videos. Size and brightness are not remembered per show.

## Dialogue in the lower black bar

When there are black bars above and below the picture, Koi can put dialogue in the lower bar so that it doesn't cover the picture. Dialogue at the top of the picture, signs and effects stay where they are. Turn it on in **Settings → Subtitles → Place dialogue in the lower black bar**. It is off by default. Koi measures black bars that are part of the video itself during playback. Dialogue in SRT and other text subtitles can go into those too, but ASS subtitles can't.

## Text subtitle style

Adjust the font, bold, size, position, outline and color of SRT and other text subtitles in **Settings → Subtitles → Text subtitle style**, with a preview. For the font, you can choose the built-in sans font, the serif font once you have downloaded its font pack, and fonts you have imported from a phone or computer. If you later delete the font you chose, Koi uses the built-in sans font. ASS subtitles use their own style and aren't affected.

## Subtitle render resolution

By default, Koi chooses the resolution for rendering ASS subtitles to suit your device. In **Settings → Subtitles → Subtitle render resolution**, you can fix it to one value. Higher is sharper but takes more performance, and Koi still lowers it automatically when the device can't keep up. 4K is only sharper when the TV output is 4K. The playback info shows the current resolution.
