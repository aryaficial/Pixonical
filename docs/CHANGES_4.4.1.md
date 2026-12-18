# Pixonical 4.4.1

## Camera
- Live picture now stays on the graphics processor: no per-frame copy, rotation, read-back or border drawing
  on the CPU. The result is drawn straight onto the viewfinder.
- Video records from that same picture, so look, light and border are in the clip. Sound is recorded with the
  microphone and joined in the file. No second processing pass.
- Light effects rewritten: they find the real light sources in the scene and respond to them (Glow, Streak,
  Rays, Leak, Blown-out, Rim). Every camera keeps a light chooser, including Off.
- Two new filters: Blast (blown-out, over-lit subject) and Halo (glowing edges of the main subject).
- Borders: White and Black print, plus Instant, Film, Slide and camera screens (VHS, Handycam, DV, Digicam,
  Security, Viewfinder). Borders no longer change the picture size; off by default except on some cameras.
- 36 cameras.

## Visualizer
- Shape panel uses icon tiles instead of text chips.

## Audio editor
- Dragging scrolls; tapping seeks; select a range by touching and holding.

## Checks
- JVM tests: 206 run, 5 known asset-path failures (unchanged). OpenGL ES check on a headless driver.
- Not built with the Android SDK; not run on a device.
