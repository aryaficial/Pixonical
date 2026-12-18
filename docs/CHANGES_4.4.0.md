# Pixonical 4.4.0 (final)

- **Duration selector** (TrimBar): capped at 380 dp wide, larger edge grab area, slow fine-drag when the finger is held above the bar. Used everywhere the trim bar is used.
- **Audio visualizer** defaults to azure blue.
- **Icon panels**: remaining stacked text buttons in the video, photo, visual and audio panels are now icon tiles.
- **Audio editor**: Spacing option removed. New Effects tool: tap a sound effect to preview, add it at the playhead, drag its chip in the effects lane to move it, set its volume or remove it. Effects are mixed with the track and cut at the track end.
- **Sound effects**: about 70 built-in effects (funny, emotional, meme-style, impacts, whooshes, alerts, ambience) in both the audio and video editors (Sound FX). They are synthesised on the phone, so they are meme-style imitations, not recordings of famous clips.
- **Digicam**: 34 cameras, each with its own grain, exposure, colour and default border, measured to be clearly different from each other (see CameraVarietyTest).
  - 13 border styles on every camera.
  - Date/time stamps on every camera, 7 colours, 6 positions, time and date+time formats.
  - **Light effects** on every camera (Off + 10: glow, leak, flare, streak, rays, prism, beam, haze, neon, blown-out). The effect finds the brightest part of the scene, follows it, takes its colour and scales with its strength. Amount slider per camera.
- Fixed: a GLSL reserved word in the light shader (found on the Mesa GL harness).
