# Pixonical 4.5.0

Not built on Android or run on a device in the authoring environment (no Android SDK there). The core, image and
video engine logic is covered by JVM tests; the app-module screens were only checked for syntax.

## Stickers
- Edges of the bundled stickers were cleaned: stray specks and holes removed, ragged outlines smoothed, soft edges.
- The whole Pet memes folder (66 stickers) and 20 other cut-off or damaged stickers were removed. 915 stickers in 36 folders remain.

## Editor workflow and history (photo and video)
- The standalone VHS, Colours, Pixelate and Motion blur tools are gone from the photo editor; their controls live under Effects in both editors (shared `FxExtras`).
- Filters and effects work like radio buttons: choosing one replaces the previous one; tapping it again (or None) clears it.
- Every tool is now one history step. Presets, sliders and other changes made inside a tool are recorded when you press Apply and undone or redone together; Cancel discards them. Undo and redo inside an open tool step through that tool's own changes first. Implemented once in `core/ToolSession` and used by both editors.

## Smart guides and Nudge (photo and video)
- Dragging an object snaps its centre and edges to the canvas centre and edges and to other objects, and to equal spacing between objects. Guide lines, distance labels and hints ("Centred on the canvas", "Same horizontal alignment as ...", "Equal spacing detected") show while you drag.
- Resizing snaps to canvas and object edges; rotating snaps to 45 degree steps with an "Angle" hint.
- Nudge in the selected object's toolbar: four arrows, a fixed small step, hold to repeat; a held burst is one undo step.
- Snapping and distance labels can be switched off in the More menu (remembered).
- The shared logic is `core/SmartGuides` (pure Kotlin, 12 tests).

## Universal colour picker
- One picker (`studio/color/UniversalPicker`) replaces the old swatch rows everywhere: text, outline, shadow, box, shapes, brush, backgrounds, visualisers, collage, ASCII, video, and the standalone tools that used `Swatches`.
- Panel row: all colours, eyedropper, recent colours, presets. Full picker: recent, colours in this project, your saved colours, 12 palettes plus an every-hue grid, colour wheel with HEX and RGB, colours from a picture, and (for text, shapes and photo backgrounds) gradients.
- Eyedropper copies the screen and lets you press and drag with a magnifier, so it can take a colour from the canvas, an image, a video frame or any part of the editor.
- Gradients: linear, radial, angular and mirrored; any number of colour stops (drag, add, remove, recolour); angle, opacity, intensity; reverse; 24 presets; save and delete your own.
- Gradient fills render for text and shapes (photo and video overlays) and the photo background. Old projects and colours are unchanged.
