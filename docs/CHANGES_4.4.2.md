# Changes in 4.4.2

- **Draw panel**: icon tiles for every brush and a new shape tool (line, arrow, rectangle, ellipse, triangle, diamond, star) with an optional fill.
- **Sound effects**: library replaced by 49 sounds (memes, funny voices, emotional, impacts, transitions, UI). Voices are built from a glottal source and moving vowel resonances, horns and strings from filtered rich waves, most with a small room reverb. New list UI with a waveform preview per sound.
- **Camera borders**: text now measured to fit, so labels no longer overlap. The slowness was the old per-frame CPU path, replaced by the GPU path in 4.4.1.
- **Digicam**: filters now run a sensor chain (early highlight clipping, sharpening halos, CCD smear, purple fringing, chroma bleed, noise-reduction smudge, JPEG blocks, limited resolution, flash falloff) on the GPU, with profiles per camera body.
- **Always animations**: new "Always" tab in the Animation panel with 11 looping movements (pulse, breathe, heartbeat, float, sway, wobble, shake, spin, flicker, drift, jelly) and a speed slider, for clips and overlays, in preview and export.

Not verified: no Android build, no run on a device. Sounds are synthesized in the spirit of well known memes, not recordings.
