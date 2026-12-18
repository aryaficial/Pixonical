# Pixonical 4.1.0

## Not verified
**Not built, installed or run.** No Android SDK was available. No APK is included.

## Bugs fixed
- **Ghost photos in the Digicam gallery.** With "Save to: Phone gallery" each shot was stored twice and
  Delete removed only the app's file. The phone copy then appeared as a separate entry offering only Edit.
  Delete now removes the app file and its copies in Pictures/Movies `Pixonical`; copies are remembered
  when made; leftover entries can be deleted and shared. Android may ask you to confirm.
- Other exports in `Pictures/Pixonical` are no longer listed as camera shots.
- The camera's gallery button and the viewer refresh after a deletion.
- Panels no longer change height between categories.

## Changes
- Editor panels: fixed height; drag the handle or title to expand, collapse or close.
- Stickers: grid fills the panel, selection highlight, each category starts at the top.
- Text: icon tabs, font preview cards, bold/italic/alignment buttons.
- Video: animated animation and transition libraries, effect previews, all filters in one row,
  drag-to-crop box, ratio shapes, icon actions. Animation selects the clip at the playhead.
- Visualiser: palette swatches, font previews.
- Digicam: all filters in the quick row; shutter blink and vibration at the moment of exposure.
- Home: full-width drawn camera. New switch. New launcher icon. Version 4.1.0 (9).

## Not done
- Panels move up and down only; they do not float freely.
- Speed, Volume, Timing, Opacity and the visualiser Position panel remain slider panels.
- Adjust and the visualiser Style panel are unchanged apart from the fixed height.
- No release APK or signing.

## Checks run
- 3 new plain-JVM tests (shot names, panel drag, crop box): passed. The older tests were not rerun.
- Kotlin compiler pass without Android libraries: no syntax errors. This does **not** type-check
  Android or Compose calls, so build errors are possible.

## Test on a phone
Capture, delete, restart the app; delete an old ghost; each editor panel (switch categories, drag,
keyboard open in Text); crop box drag; shutter; switches in both themes; launcher icon.
