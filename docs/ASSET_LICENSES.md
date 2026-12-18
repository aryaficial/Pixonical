# Asset sources and licences

Nothing is downloaded while the app runs. Every picture, font and look listed here is inside the
project.

## Stickers

| Set | Count | Source | Licence |
|---|---|---|---|
| Vector stickers, including all cat and dog reactions | 313 | Drawn in code for this project (`image-engine/src/main/java/com/mediastudio/image/draw/*Stickers.kt`) | Original work, part of the project |
| Emoji-style stickers | 289 | Twemoji 14.0.1 vector art, taken from the TeX Live package `twemojis` 1.3.1 (`all-twemojis.pdf`) | CC BY 4.0 |

### Twemoji attribution (required)

> Emoji graphics: Twemoji, copyright 2019 Twitter, Inc and other contributors, licensed under
> CC BY 4.0: https://creativecommons.org/licenses/by/4.0/

Changes made: the selected drawings were converted to a compact vector format
(`image-engine/src/main/assets/stickers/twemoji.txt`) and are drawn with a white sticker edge.
Each one, with its code point and categories, is listed in [emoji_stickers.tsv](emoji_stickers.tsv).
The converter is `tools/make_emoji_pack.py`. The app shows this credit under **Settings** and in
each emoji sticker's preview. Keep the credit if you distribute the app.

The TeX wrapper itself (LPPL) is not included.

### Meme pictures

No photographs, published meme images, film or television frames, or third-party characters are
bundled, and none were scraped. The cat and dog reactions are original drawings with original
captions. To use a picture of your own, add it with the editor's **Picture** tool.

Animated (GIF) stickers are not included.

## Fonts

Bundled fonts and their licence texts are in
`image-engine/src/main/assets/fonts/LICENSES.txt`. Studio Pixel, Studio Dot, Studio Bubble and
Studio Racer were created for this app.

## Brand artwork

| Asset | Source |
|---|---|
| Launcher icon (pixel P) | The logo image supplied by the project owner, cut out and resized without redrawing |
| "Pixonical" wordmark | The text logo image supplied by the project owner |
| Compact camera illustration (`digicam.png`) | Drawn for this project; shows no real brand or product |

Check that you hold the rights to the two supplied images before publishing the app. The supplied
screenshots of other apps and the camera photograph were used as references only and are not
included.

## Icons and camera looks

The interface icons (`res/drawable/ic_t_*.xml`) and the retro camera looks (their names and
processing values) were made for this project.

## Libraries

OpenCV, PdfBox-Android and AndroidX including CameraX (Apache License 2.0); Kotlin and coroutines
(Apache License 2.0); JUnit (tests only, Eclipse Public License). Gradle downloads them at build
time; their licence files travel with them.

## Sticker collection (4.4.8)
1,001 pictures supplied by the app's owner (`sticker_collection_under_30mb.zip`), bundled as supplied. Their rights are the owner's responsibility; some show photos of real people and well-known images, so check this before publishing the app.
