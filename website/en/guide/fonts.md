# Subtitle fonts

ASS subtitles name the fonts they want. Koi looks for them in this order:

1. Fonts that come with the video file (MKV attachments, and fonts in external MKS subtitles)
2. Fonts in the device's system
3. Fonts you have imported and font packs you have downloaded in **Settings → Subtitles → Subtitle fonts**, and fallback fonts synced from a Jellyfin server
4. If the font isn't found anywhere, another font chosen by the substitution rules

The built-in font is Noto Sans CJK (a sans font). It uses Simplified Chinese, Traditional Chinese (Taiwan or Hong Kong), Japanese or Korean glyphs depending on the language of the subtitles.

## Substitution rules

Missing fonts are grouped by name into a few styles: sans, serif (Song and Mincho), Kai, rounded and monospace. For example, names that contain "宋", "明朝", "Song" or "Ming" count as serif. For each style you can choose which font replaces it: the built-in font, a font pack or an imported font.

**Recently missing fonts** lists the fonts that weren't found when this account played something recently, with the titles they belong to. You can choose a substitute for a single font, and it takes priority over the rule for its style. When you sign out of an account, its list is cleared.

Changes take effect the next time playback starts.

## Font packs

You can download two font packs. Both come from the official Noto CJK repository on GitHub, and Koi checks the files after downloading before it uses them. You can delete them when you don't need them:

- **Sans bold** (Noto Sans CJK Bold): when subtitles use bold, shows a real bold weight instead of thickening the regular weight.
- **Serif, Song and Mincho** (Noto Serif CJK): replaces missing fonts of the Song and Mincho kind. Without it, sans is used. You don't need to download it if the device's system already has it.

If the TV can't connect to GitHub, you can set a [download mirror](./install.md#download-mirror), or download the files on a computer and import them as described below.

## Import fonts from a phone or computer

In **Settings → Subtitles → Subtitle fonts → Import from a phone or computer**, the TV shows a local network address. Scan the QR code with a phone on the same local network, or open the address in a browser on a computer, then choose the font files to upload. You can upload TTF, OTF and TTC fonts and a fansub group's zip font packs, several at a time. Fonts with the same file name but different contents are all kept. Receiving stops when you leave this page.
