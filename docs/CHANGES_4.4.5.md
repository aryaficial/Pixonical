# 4.4.5 – Digicam: less grain, batch import, speed

- **Grain capped.** One cap (`DigicamLook.tamed()`) is used by the live GPU path and the saved CPU path; the extra speckle, colour-noise, smear and block-edge amounts in the shader were lowered. Cameras keep their character, none buries the picture in noise. Nokia posterisation raised slightly so it stays distinct from 5S.
- **Batch import.** The Digicam picker now selects several photos. One photo opens the usual review; several open the batch screen: preview (hold the compare button to see the original), photo strip with "+" and "Apply all", camera carousel, Effects (Reset, Glow, Remove). The tick develops every photo at full size one at a time and opens the Digicam gallery.
- **Speed.**
  - Imported-photo previews are developed on the GPU instead of the CPU.
  - No pixel array is built for the preview.
  - Next photo is decoded while the current one is developed.
  - Settings write only the keys that changed.
  - Digicam gallery thumbnails are cached in memory with at most three decodes at a time; clip thumbnails are scaled.
  - The in-app picker reads photos and videos in parallel, shows the last list instantly on reopening, and no longer loads twice on opening.
- Tests: new GrainCapTest; CollageLayoutTest updated for the Scatter layouts.

Not done: filtering existing video files (only photos in batch).
