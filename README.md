# Pixonical 4.4.4

An offline Android media editor: retro digital camera, photo, video, audio, PDF and music
visualiser studios, plus single-purpose tools. All processing happens on the device.
Pixonical is the upgrade of Media Studio 3.0 and keeps its application ID, so it installs over it
when both are signed with the same key.

## Verification status — read this first

**Version 4.4.4 has not been built with the Android SDK and has not been run on a device or
emulator.** The plain-JVM tests were run; Android code was only reviewed. The APK size has not
been measured. If the build reports errors, send back the first messages (file, line and text).

Build with `./gradlew testDebugUnitTest assembleRelease`; the APK is in
`app/build/outputs/apk/release/`. See [docs/CHANGES_4.4.3.md](docs/CHANGES_4.4.3.md).

## Documents

- [Changes in 4.4.1](docs/CHANGES_4.4.1.md)
- [Changes in 4.4.0](docs/CHANGES_4.4.0.md)
- [Changes in 4.2.0](docs/CHANGES_4.2.0.md)
- [Build instructions](docs/BUILD.md)
- [Testing report](docs/TESTING_REPORT.md)
- [Performance report](docs/PERFORMANCE_REPORT.md)
- [Known limitations](docs/KNOWN_LIMITATIONS.md)
- [Asset and library licences](docs/ASSET_LICENSES.md)

## New in 4.0.2
- Perspective: four independent handles with a live homography preview, vertical/horizontal correction sliders.
- Stretch: brush-based Liquify (Warp, Swirl left/right, Squeeze, Inflate, Restore) with undo/redo and reset.
- Effects with real thumbnails; shared zoom/pan with spring settle; monochrome editor icons; categorised Settings.
- GIF Maker: one video or several pictures, reorder, text and emoji stickers (drag, size, colour) drawn into every frame.
- Digicam gallery: full-screen swipeable viewer with share, edit, save and delete.
- Quick tools start only after the bottom button is pressed.

## New in 4.0.1

- Pixonical name, launcher icon and home wordmark; rose-pink accent on graphite, dark by default,
  with a light theme
- Colour tool icons in circular containers
- Retro digicam: a live camera with 53 original looks, strength, flash, timer, grid, zoom,
  exposure, date stamp, hold or slider comparison, and saving without a watermark. Looks can also
  be applied to an existing photo.
- Photo and video selection screens with folders, search and sorting; blank canvas
- 602 stickers in 24 categories with search, favourites and recent; flip for video stickers
- Reworked loading and audio-to-video export for speed; not yet timed on a phone
  (see the performance report)

## The studios

Editors have a preview, a contextual toolbar that follows the selection, undo/redo (60 steps)
and an export panel.

### Photo

- Selection screen, system file picker, or blank canvas in preset and custom sizes
- Crop, perspective correction, resize, stretch, rotate, flip, canvas shape and background
- 14 adjustments, 32 filters, 25 effects; hold or slide to compare with the original
- Text with 24 bundled and 4 device fonts: colour, gradient, bold, italic, alignment, outline,
  shadow, background box, letter and line spacing
- Stickers; extra photos as layers; move, scale, rotate, flip, opacity, order, duplicate
- 9 brush styles and an eraser, and brush-on blur or pixelate
- Background removal
- Export as JPEG, PNG or WebP with quality, size and target file size. Saved pictures carry no
  location or camera metadata.

### Video

- Timeline with a main clip track, overlay items and sounds
- Trim, split, duplicate, reorder, merge, reverse, speed from 0.25× to 8×
- Frame shapes, crop, position, scale, rotation, flip, opacity
- Adjustments, filters and effects per clip, with hold to compare
- 17 transitions; 12 entry and exit animations for clips, text, stickers and pictures
- Import sound, extract it from video, replace, mute, volume and fades
- Export MP4 (480p to 2160p, 24 to 60 fps, H.264 or HEVC, quality or target size), GIF,
  the current frame, or sound only

### Audio

- Join several sounds, split, keep or cut out a selected part, reorder, add silence
- Volume, fades, speed with or without pitch change
- Noise removal with a learned noise profile and comparison with the original
- Export as AAC (.m4a), WAV or FLAC

### PDF

- Create a PDF from pictures; combine, reorder, rotate, duplicate and delete pages
- Save pages as pictures, or extract embedded pictures

### Visualiser (audio to video)

- 17 animated styles with colours or a picture background, titles and progress bar
- 16:9, 9:16, 1:1 and 4:5; 480p to 1440p at 24, 30 or 60 fps

## Tools

The **Tools** screen has search and filters: background removal, image and video compression and
resizing, format conversion, metadata removal, frame extraction, GIF tools, speed, audio noise
removal and volume, media information and before / after comparison.

## Background removal

It uses classical image analysis (GrabCut and a guided filter), not AI. Draw a box tightly around
the subject, then use **Restore**, **Erase**, **Magic tap**, **Smart keep** and **Smart remove**.
Hair, glass and subjects coloured like their background need manual touching up.

## Privacy and permissions

- The manifest removes `INTERNET` and `ACCESS_NETWORK_STATE`, including any a library might add.
  Check this under **Merged Manifest** in Android Studio after the first sync.
- No accounts, advertising, analytics, tracking, AI, cloud processing or downloads.
- `READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO` (with selected-only access on Android 14+), or
  `READ_EXTERNAL_STORAGE` up to Android 12L: only to list photos and videos on the selection
  screens. `READ_MEDIA_AUDIO` (same fallback) lists sounds in the audio browser. If refused, the
  system file picker still works.
- `CAMERA`: asked for when the camera screen is opened.
- `WRITE_EXTERNAL_STORAGE`: Android 9 and older only, to save camera photos to the gallery.
- Originals are only read. Temporary files are removed after jobs and at app start.
- Waveforms are remembered in the app cache (at most 200) as loudness numbers under hashed file
  names. Clearing the app cache removes them.

## Where results go

Finished files from the editors and tools are kept in the app's private storage and listed in
**History**. Use **Save** to copy one elsewhere, or set an export folder in **Settings**.
**Uninstalling the app removes the private copies.** Camera photos go to the phone's gallery.

## Project layout

```
app/            Compose interface: home, camera, selection screens, studios, tools
core/           Jobs, files, settings, history, undo, device profile
image-engine/   Layers, rendering, filters, effects, text, stickers, camera looks, background removal
video-engine/   Timeline, OpenGL ES compositor, export, GIF, visualiser
audio-engine/   Decoding, mixing, playback, waveforms, noise reduction, AAC/FLAC/WAV output
pdf-engine/     PDF page writer, page renderer, page arranging, merge and extraction
tools/          Script that rebuilds the emoji sticker pack
```

Versions are listed in `gradle/libs.versions.toml`.


## Added in this revision

- Home screen studios: Collage maker, ASCII maker.
- Photo editor panels: Motion blur, VHS, Pixelate (with dithering and palettes), Color extractor. The same effects have settings in the Video editor's Effects panel.
- Beat marker: Audio editor "Beats" panel (tap to mark, nudge, snap to peak, suggest, save as JSON/CSV/TXT); the Video editor imports the marks, shows them on the timeline and can cut clips on them.
- Color extractor: "From photo" in every colour picker.
- Collage: icon tiles for the canvas shape, outlines (circle, heart, star, ...), scatter layouts and a freestyle mode.
- Digicam: favourite filters (newest first) and a film texture pass (clumpy grain, colour speckle, dust).

Not compiled in the authoring environment (no Android SDK): build and run the tests before shipping.
