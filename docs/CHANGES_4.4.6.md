# 4.4.6 – Digicam: photos and videos in batches, faster processing

- **Picker.** Digicam asks "Photos" or "Videos", then lets you select many of that kind (never mixed). With a batch open, "+" adds more of the same kind.
- **Videos get camera looks.** New `VideoTools.applyLook` (video-engine): decodes, runs every frame through the Digicam GPU developer, re-encodes to MP4 and copies the original sound. Output long side is limited to 1280 px to keep it fast. Falls back to the software encoder if the hardware encoder fails.
- **Parallel saving.** Photos save two at a time (read / GPU develop / write overlap); videos one at a time. Progress reads "Saving n of N", then the Digicam gallery opens.
- **Memory.** Batch items keep only a thumbnail; the preview picture is read on demand and the last five are cached, so 60 items no longer hold 60 bitmaps.
- Thumbnails of picked items are made two at a time from sub-sampled reads.
- Only the last saved picture builds the gallery-button thumbnail.
