# Known limitations

## Verification

- Version 4.3.0 has never been built with the Android SDK or run on a device.

## Camera

- The live preview is processed on the processor; on slower phones it lowers its resolution.
- JPEG-style compression marks of a look appear on the captured and reviewed picture, not in the
  live preview, so the preview can differ slightly from the result.
- Camera photos are saved to the phone's gallery and do not appear in the app's History.
- The largest photo size is limited by available memory.
- Flash, zoom and exposure ranges depend on the phone. No video recording.
- The looks are original designs; they do not reproduce any particular camera.

## Not done in 4.0.2
- Digicam: no video mode, no camera-icon selector with thumbnails, and no per-camera date-stamp/border settings beyond the existing options.
- Quick tools other than GIF Maker keep their existing option screens; no new per-tool redesign.
- No performance audit was possible without a device; the GIF picture path is not benchmarked.
- Zoom spring is in the photo editor; the video editor does not use it.
- Photo preview after Perspective apply (low-resolution/transparent corner) was not investigated.

## Stickers

- No animated (GIF) stickers.
- No photographs or well-known meme pictures. Published memes are copyrighted and could not be
  downloaded or licensed here, so the cat and dog reactions are original drawings. This does not
  meet the request for authentic internet meme images. Use the editor's **Picture** tool for your
  own meme files.
- The photo editor still takes photos only; the video editor takes photos and videos.
- Perspective sliders and corner handles are independent: dragging a corner does not move the sliders.
- Digicam photos taken before this version are not in the Digicam gallery unless they are in Pictures/Pixonical.

## Editing

- Unfinished edits cannot be saved and reopened. They are lost if you leave the editor or Android
  closes the app.
- No templates, blend modes or keyframes.
- Video comparison is hold only; the slider is for photos and the camera.
- One job runs at a time and there is no background service; keep the app open during exports.

## Formats

- No MP3 encoding and no FFmpeg. An MP3 can be copied unchanged with the converter's *Original*.
- Video output is MP4 or GIF; MP4 has no transparency.
- Supported formats, sizes and HEVC depend on the phone's codecs.
- GIFs are limited to 900 frames and 256 colours per frame. FLAC and WAV output is 16-bit.
- Password-protected PDFs are not supported. Rearranged PDFs lose page links and fillable forms.
- Very large pictures and PDF pages are limited by memory.

## Loading

- A file still being decoded cannot be played past the decoded point; playback waits there.
- If a damaged file fails part way during playback, an error is shown at that time.
- Background removal and noise removal are classical processing and need manual help on hard cases.

## Notes for 4.2.0
- The noise reducer removes steady and slowly changing noise (hiss, fan, hum). It cannot reliably
  remove other voices, music or sudden sounds. It has been measured on synthetic signals only.
- Only ARM (arm64-v8a, armeabi-v7a) builds are made; x86 emulators are not supported.
- The release build is signed with the debug key. Use your own key before publishing.

## Notes for 4.3.0
- Recorded video is the plain camera picture: looks, temperature, hue and beauty show in the
  viewfinder and in photos only. Manual ISO and shutter speed do affect video.
- Beauty is skin smoothing and glow. Face slimming and eye enlarging are not included.
- ISO and shutter speed need a camera that allows manual sensor control.
- On the graphics processor the simulated in-camera JPEG artefacts are not applied.
- Voice focus cannot remove a sound that happens while someone is speaking, and is not for music.

## 4.4.0
- Not built or run on Android in the authoring environment; verified with JVM tests and a headless OpenGL ES check only.
- Light effects follow the scene's brightest area, not device motion sensors.
- (Replaced in 4.4.1: video now records the filtered picture.)
- Sound effects are synthesised, not authentic meme clips.

## 4.4.1
- Not built or run on Android in the authoring environment. The live camera and video recording are new code
  that has never run on a phone; frame rates and save times have not been measured.
- Video recording draws the filtered picture into the hardware encoder. If a phone's graphics processor cannot do
  this, the camera falls back to the old path: a slower preview and plain (unfiltered) video.
- Clips are recorded at the live picture's size (up to 1280 long side), not at the camera's full video quality.
- Light effects follow the brightest parts of the picture (up to three), found on a coarse grid; very small
  or short lights may be missed. They do not use motion sensors.
- Border HUD screens (VHS, Handycam, DV, Digicam, Security, Viewfinder) show the time of day, not recording time.
- Photos with a border are framed on the processor after development; very large photos may still take a moment.

## 4.4.2
- The CPU fallback for the camera (used only if the GPU path fails) lacks the new digicam sensor stages.
- Sound effects are synthesized; they imitate the character of well-known meme sounds but are not recordings.
- Loop animations are not saved with projects beyond what the project model already stores; checked only by unit tests.

## 4.4.3
- The subject finder is a colour heuristic, not a recogniser. It prefers skin tones (people) and accepts other things that stand clear of their surroundings near the middle, so pets work but a coloured object can be taken too; a subject that looks like its background, or several people spread across the frame, can fool it. A real segmentation model would be better but needs a model file or library that cannot be fetched or checked here.
- The CPU fallback camera path still uses the older Blast/Rim (no subject).
- Shapes drawn before 4.4.3 are strokes, not objects.

## 4.4.4
- Not built or run on Android in the authoring environment. The 4.4.3 package had a missing function in the camera code that would have stopped it compiling; it was removed along with the Blown and Rim light effects, but other compile errors in the app module cannot be ruled out until it is built.
- Camera speed was improved by cutting shader work and the live-resolution limits; the effect on real phones has not been measured.
- Grain, row banding and edge noise were added to the digicam sensor stages on the graphics processor only; the CPU fallback does not have them.
- Voice focus finds the main voice by pitch (70 to 420 Hz). It was checked on synthetic voices only, not on real recordings. It can mistake a second talker with a similar pitch for the main voice, and music or a whisper is not treated as a voice. If no voice is found, only steady-noise reduction is applied.
- Automatic saving writes to Downloads/Pixonical (Android 10+). On Android 8 and 9 it needs the storage permission, which may be refused; choose a folder in Settings, Media and storage if saving fails.
- Collage maker: up to 9 pictures, solid or gradient backgrounds, no text or stickers, and no free-form dragging of cells.

## 4.4.5
- Videos get the look at up to 1280 px long side, up to 30 fps, one video at a time; speed depends on the phone (each frame goes through the GPU and back). `applyLook` was never run on a device.
- Up to 60 photos per batch.
- Not built or run on a device here; speed gains are not measured.

## Stickers (4.4.7, 4.4.8)
- The stickers were restyled (gradient and gloss finish), not redrawn one by one; the emoji pack is still Twemoji art (CC BY 4.0).
- Stickers made from photos are not recoloured by the finish. A large photo's background removal can take a few seconds.

## 4.5.0
- Not built or run on Android here; the app module has never been compiled in the authoring environment, so compile errors cannot be ruled out.
- Smart guides and Nudge work on one selected object. There is no multi-select or grouping in either editor, so those cases are not covered (the guide engine itself accepts any box).
- Guides use the object's rotated bounding box. Video overlays snap to the frame and to other overlays visible at the playhead.
- Gradients are available for text, shapes and the photo background. The video background, visualisers, brush strokes and the standalone tools take solid colours only.
- The eyedropper reads a copy of the screen, so it picks what is drawn (including filters and the scaling of the preview), not the original pixel of a photo. If the screen cannot be copied it falls back to a plain drawing without the video preview.
- Pet memes and 20 other stickers were removed rather than redrawn.
- 4.6.0 is not Android-built or device-tested; it was checked by a syntax parse and plain-JVM tests only.
- The Digicam batch editor no longer has Remove, so a photo cannot be dropped from an import once chosen. Per-photo edits are not saved into the camera's default setup.
- Auto-saving exports to the device uses the chosen save location; if that needs a permission or folder that is not set, the file stays in the app only.
- The audio editor is still one track (clips play one after another, with silence gaps). Clips can be selected, trimmed, moved (reordered), split and deleted on the timeline, but they cannot overlap or sit on separate tracks. Dragging a clip does not auto-scroll at the screen edge.
- 4.7.0 is not Android-built or device-tested (syntax parse and plain-JVM tests only).
- Audio editor is now multitrack (layers). Tracks have no mute/solo/per-track volume yet; volume, fades and speed are per clip. A clip cannot overlap another on the same layer (it snaps to the nearest free spot); put it on another layer to overlap. Trimming a clip's end leaves the clip after it in place. Vertical auto-scroll while dragging a clip is not implemented.
- Android cannot ask for permissions at install time. The app asks once on first launch (photos, videos, sounds, then the all-files switch, which opens a system settings page). Declining still leaves the system file chooser.
- Digicam batch editor: Reset and Remove are back as tiles; Remove only shows with more than one photo.
- 4.8.0 is not Android-built or device-tested (syntax parse and plain-JVM tests only). The sticker pack was trimmed by reading circled screenshots; orientation was audited for bouquets only, other folders may still contain rotated images.
- Audio: no per-layer volume or solo (mute only); clips on the same layer cannot overlap; no vertical auto-scroll while dragging a clip.
- 4.9.0 is not Android-built or device-tested here. The APK size was not measured (no Android build available): the native image library, camera and PDF libraries remain the largest parts, so the size is not verified; stickers and 32-bit support were deliberately kept.
- Name shortening (R8) is on for release builds; if a release build crashes in PDF or image code, restore "-dontobfuscate" in app/proguard-rules.pro.
- 4.9.1: shutter speed could not be tested on a real camera. Phones whose camera does not report any exposure-time range still show "This camera does not allow the shutter speed to be set."
- 4.9.2: the ring on tap does not move the camera's focus point (the viewfinder is drawn by the app, so the touch position is not mapped to the sensor); it only anchors the exposure slider.
