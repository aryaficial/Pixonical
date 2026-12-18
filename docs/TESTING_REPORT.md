# Testing report — Pixonical 4.0.2

## Not tested

- **No Android build.** Gradle sync, resource processing, the Compose compiler and APK packaging
  have not run.
- **No device or emulator.** No screen, gesture, camera, codec, OpenGL, audio playback,
  permission, picker, OpenCV or PdfBox behaviour of this version has been observed.
- No instrumented or screenshot tests exist.

## Refinement round (4.0.1 changes) — what was and was not checked

Run: stub type check of all modules (628 app classes, no errors), 153 JVM tests (new: perspective
slider geometry), Compose call check. **Not run:** any build, device, emulator or screenshot. The
following were changed but never seen on a screen: unified All/Photos/Videos picker, audio browser
and its MediaPlayer preview, the toolbar "more" menu, the thin sliders, the Stretch and Perspective
panels, blur presets, zoom reset, the fixed-height video tool area, Digicam auto-save, the Save-to
setting, the Digicam gallery, and Home delete/open-in-editor. Treat all of them as untested.

## 4.0.2 round — what was and was not checked
- Run: pure-JVM unit tests (170 pass, including liquify, perspective fitting, GIF overlay blending) and a stub-based Kotlin type check of every module.
- Not run: no Android build, no device, no emulator. Live perspective/liquify gestures, GIF text placement, the Digicam pager and all timings are untested on hardware. No performance figures are claimed.

## Checks that were run

All ran on a 2-core Linux computer with Kotlin 2.0.21.

| Check | Result |
|---|---|
| 149 unit tests of platform-independent code (plain JVM) | Passed |
| Type check of all modules against hand-written stand-ins for Android, Compose, CameraX, OpenCV and PdfBox | No errors |
| Custom search for Compose functions called from the wrong place | 20 reports, each judged a false report of the checker |
| All XML files parsed; resource references resolved | 153 files, nothing missing |
| Sound loader run with a stand-in decoder: sharing, parallel work, cancelling, failures, early playback, waveform reuse, clean-up, 150 rounds of random use | Passed (26 checks, repeated 3 times) |
| Stickers, camera looks and visualiser styles drawn with a desktop stand-in for the Android canvas | Rendered and looked at |
| Video compositor shaders in desktop Chrome (WebGL) | Compiled for version 3; the shader file is unchanged |
| GIF reading and writing, metadata removal, PDF page writer against desktop tools | Done for version 2; not repeated |

The stand-ins only describe how the libraries were expected to look. A wrong expectation passes
the type check and fails the real build, so build errors remain possible, especially in the
CameraX and Compose code.

The sound loader check found two faults, both fixed before the final run: clearing could hang
while other files were being read, and a rare timing could leave a temporary file behind.

## Test these on a phone

1. Build, install over version 3, open every screen in dark and light theme.
2. Camera: both lenses, flash, timer, zoom, several looks, save, check orientation in the gallery.
3. Refuse, partly allow and fully allow photo access.
4. Open a long song: the waveform should fill in while you can already press play.
5. Close it and open it again: the waveform should appear at once.
6. Visualiser: export from an M4A and from an MP3; listen for sound staying in step to the end.
7. Cancel an export half way, then export again.
8. Stickers: search, favourite, add to a photo and to a video, flip, undo.
9. A large video and a large photo, watching for crashes from low memory.

## 4.0.3

Changed: eight quick tools removed; universal media picker; GIF/PDF/other tools share it; shared option rows with icons; audio visualiser "building" overlay; perspective redraw; Digicam rebuilt (30 cameras with icons and per-camera effects, instant save, video mode, Recent/Album gallery with viewer, settings); Material3 opt-in flags for the Theme.kt errors.

Verified: 183 JVM unit tests pass; the whole app type-checks against stub Android/Compose APIs.

NOT verified: no Gradle/Android build was run, nothing was run on a device or emulator. The camera icons, perspective look, video recording and Digicam gallery have never been seen on a screen. Video clips are recorded unfiltered (the look shows only in the live preview). Applying Digicam looks to existing videos, and "Recently deleted", are not implemented.
