# Pixonical 4.9.5

### A complete offline media creation and editing studio for Android.

Pixonical is an offline Android media editor bringing together retro digital photography, photo editing, video production, audio editing, PDF utilities, music visualisation and everyday media tools in one application.

Designed around privacy, creative freedom and on-device processing, Pixonical gives you a collection of powerful media tools without depending on cloud services.

Pixonical is the evolution of Media Studio 3.0 and retains its original application ID, allowing upgrades over existing installations when signed with the same key.

---

## Overview

Pixonical combines multiple creative studios and single-purpose utilities into one application.

- Retro digital camera with original camera-inspired looks.
- Advanced photo editing studio.
- Multi-track video editing and exporting.
- Audio editing and processing.
- PDF creation and page management.
- Music visualisation and audio-to-video creation.
- Dedicated tools for image, video and audio processing.
- Collage and ASCII art creation.

**Completely offline.** All media processing takes place locally on the device.

---

# Studios

## 1. Retro Digicam

Rediscover the character of vintage digital photography.

- Live camera with 53 original looks.
- Strength adjustment and flash.
- Timer, grid, zoom and exposure controls.
- Date stamping.
- Hold or slider comparison.
- Save photographs without watermarks.
- Apply camera looks to existing photographs.
- Full-screen gallery with swipe navigation.
- Share, edit, save and delete photographs.
- Favourite filters and film texture effects, including grain, colour speckle and dust.

## 2. Photo Editor

A complete image editing environment with layers, adjustments and creative effects.

**Canvas and transformations**
- Crop, resize, rotate and flip.
- Perspective correction.
- Stretch and Liquify tools.
- Canvas shapes and backgrounds.
- Preset and custom canvas dimensions.

**Adjustments and effects**
- 14 adjustments.
- 32 filters.
- 25 effects.
- Motion blur, VHS and Pixelate effects.
- Pixel dithering and colour palettes.
- Colour extractor.
- Original-image comparison.

**Text and typography**
- 24 bundled fonts and 4 device fonts.
- Text colour and gradients.
- Bold, italic and alignment.
- Outlines and shadows.
- Background boxes.
- Letter and line spacing.

**Creative elements**
- 602 stickers across 24 categories.
- Search, favourites and recent stickers.
- Additional photographs as layers.
- Layer movement, scaling, rotation and flipping.
- Opacity, ordering and duplication.
- Nine brush styles and an eraser.
- Brush-based blur and pixelation.
- Background removal.

**Export**
- JPEG, PNG and WebP.
- Quality and dimension controls.
- Target file size.
- Saved images contain no location or camera metadata.

## 3. Video Editor

A timeline-based video editing environment with multiple creative controls.

- Main clip track, overlays and audio.
- Trim, split, duplicate and reorder.
- Merge and reverse clips.
- Playback speed from 0.25× to 8×.
- Frame shapes and cropping.
- Position, scale, rotation and opacity.
- Adjustments, filters and effects per clip.
- 17 transitions.
- 12 entry and exit animations.
- Animated text, stickers and pictures.
- Import audio or extract it from video.
- Replace, mute and control audio volume.
- Audio fades.
- Beat markers imported from the Audio Editor.
- Timeline markers and beat-based cutting.

**Export formats and settings**
- MP4.
- GIF.
- Current video frame.
- Audio only.
- 480p to 2160p.
- 24 to 60 FPS.
- H.264 and HEVC.
- Quality and target file size controls.

## 4. Audio Editor

Tools for editing and processing sound directly on your device.

- Join multiple audio files.
- Split and reorder audio.
- Keep or remove selected portions.
- Add silence.
- Volume adjustment.
- Fade in and fade out.
- Playback speed adjustment with or without pitch changes.
- Noise removal using a learned noise profile.
- Compare processed audio with the original.

**Beat markers**
- Tap to create markers.
- Nudge marker positions.
- Snap to audio peaks.
- Suggest beat positions.
- Save markers as JSON, CSV or TXT.
- Import beat markers into the Video Editor.

**Export**
- AAC (.m4a)
- WAV
- FLAC

## 5. PDF Studio

Create and manage PDF documents from images.

- Create PDFs from pictures.
- Combine pages.
- Reorder pages.
- Rotate and duplicate pages.
- Delete individual pages.
- Save PDF pages as pictures.
- Extract embedded pictures.

## 6. Music Visualiser

Turn audio into animated videos.

- 17 animated visualisation styles.
- Custom colours and picture backgrounds.
- Titles and progress bars.
- Multiple aspect ratios: 16:9, 9:16, 1:1 and 4:5.
- 480p to 1440p.
- 24, 30 and 60 FPS export options.

---

# Additional Tools

The Tools screen provides searchable and filterable single-purpose utilities.

Available tools include:

- Background removal.
- Image compression and resizing.
- Video compression and resizing.
- Image and video format conversion.
- Metadata removal.
- Video frame extraction.
- GIF creation and editing.
- Media speed adjustment.
- Audio noise removal.
- Audio volume adjustment.
- Media information.
- Before-and-after comparison.

## Collage Maker

Create visual compositions using photographs and creative layouts.

- Canvas shape selection.
- Outline shapes including circles, hearts and stars.
- Scatter layouts.
- Freestyle composition mode.
- Icon-based canvas and layout selection.

## ASCII Maker

Create ASCII-style artwork using text-based visual representations.

---

# Background Removal

Pixonical uses classical image-processing techniques rather than cloud-based or AI-powered background removal.

The implementation uses:

- GrabCut segmentation.
- Guided filtering.

Available refinement tools:

- Restore.
- Erase.
- Magic Tap.
- Smart Keep.
- Smart Remove.

For better results, draw a selection box tightly around the subject before refining the edges.

Hair, transparent glass and subjects with colours similar to their backgrounds may require manual refinement.

---

# Privacy & Security

Privacy is a core design consideration in Pixonical.

Pixonical is designed to work offline, without depending on external AI services or cloud processing.

### Network permissions

- The Android manifest removes `INTERNET` and `ACCESS_NETWORK_STATE` permissions, including permissions potentially introduced by libraries.
- The merged manifest should be checked in Android Studio after project synchronisation.

### What Pixonical does not use

- No user accounts.
- No advertising.
- No analytics.
- No tracking.
- No cloud processing.
- No AI services.
- No external downloads.

### Android permissions

| Permission | Purpose |
|---|---|
| READ_MEDIA_IMAGES | Access photographs in the media selection screen |
| READ_MEDIA_VIDEO | Access videos in the media selection screen |
| READ_MEDIA_AUDIO | List audio files in the audio browser |
| READ_EXTERNAL_STORAGE | Compatibility with older Android versions |
| CAMERA | Access the camera when the camera screen is opened |
| WRITE_EXTERNAL_STORAGE | Save camera photographs on Android 9 and older |

On Android 14 and newer, selected-only media access is supported.

If media permissions are refused, the Android system file picker remains available.

### Local data handling

- Original media files are only read.
- Temporary files are removed after processing jobs and during application startup.
- Waveform information is cached locally.
- The waveform cache holds a maximum of 200 entries.
- Cached waveform data consists of loudness values stored under hashed filenames.
- Clearing the application cache removes the waveform cache.

---

# File Storage & Export

Completed files from editors and tools are stored in the application's private storage and listed in **History**.

Users can:

- Save finished files elsewhere using the Save option.
- Configure an export folder through Settings.
- Access camera photographs directly from the phone's gallery.

**Important:** Uninstalling Pixonical removes files stored in its private application storage. Export important files before uninstalling.

---

# Project Architecture

Pixonical is organised into separate modules for the interface, processing engines and supporting functionality.

```text
Pixonical/
│
├── app/
│   └── Compose interface, home, camera,
│       selection screens, studios and tools
│
├── core/
│   └── Jobs, files, settings, history,
│       undo and device profiles
│
├── image-engine/
│   └── Layers, rendering, filters, effects,
│       text, stickers, camera looks,
│       background removal
│
├── video-engine/
│   └── Timeline, OpenGL ES compositor,
│       export, GIF and visualiser
│
├── audio-engine/
│   └── Decoding, mixing, playback,
│       waveforms, noise reduction,
│       AAC, FLAC and WAV output
│
├── pdf-engine/
│   └── PDF writing, rendering,
│       page arrangement, merging
│       and image extraction
│
└── tools/
    └── Emoji sticker pack generation
```

Dependency and library versions are maintained in:

`gradle/libs.versions.toml`

---

# Build Instructions

Pixonical is an Android Studio project using Gradle.

### Requirements

- Android Studio.
- Android SDK.
- Compatible JDK.
- Gradle wrapper included in the project.

### Run tests

```bash
./gradlew testDebugUnitTest
```

### Build release APK

```bash
./gradlew assembleRelease
```

### Build tests and release APK together

```bash
./gradlew testDebugUnitTest assembleRelease
```

The generated release APK is normally located at:

```text
app/build/outputs/apk/release/
```

On Windows, use:

```cmd
gradlew.bat testDebugUnitTest assembleRelease
```

Build success and device compatibility should be verified before publishing a release.

---

# Documentation

Additional technical documentation is maintained in the `docs/` directory.

- [Build Instructions](docs/BUILD.md)
- [Testing Report](docs/TESTING_REPORT.md)
- [Performance Report](docs/PERFORMANCE_REPORT.md)
- [Known Limitations](docs/KNOWN_LIMITATIONS.md)
- [Asset and Library Licences](docs/ASSET_LICENSES.md)
- [Change History](docs/)

---

# Version Information

**Current version:** 4.9.5

Version and dependency information can be found in:

`gradle/libs.versions.toml`

---

# Official Links

- **Official Website:** https://aryaficial.github.io/pixonical-website/
- **Latest APK:** https://github.com/aryaficial/pixonical-website/releases/latest/download/Pixonical.apk
- **All Releases:** https://github.com/aryaficial/pixonical-website/releases
- **Source Repository:** https://github.com/aryaficial/Pixonical

---

<p align="center">

### Pixonical

*Create. Experiment. Preserve the moment.*

</p>
