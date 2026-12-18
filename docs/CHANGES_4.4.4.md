# Pixonical 4.4.4

- Digicam: the Blown and Rim light effects are removed (the BLAST camera now uses Streak). Filters gain sensor grain, colour speckle, CCD row banding and JPEG edge noise, with a noise floor per camera body.
- Camera speed: fewer texture reads in the filter shader (one shared blur, shorter smear and bloom loops), faster drop in live resolution when frames run long, less frequent light analysis.
- Collage maker (new, on the home screen): 1 to 9 pictures, 38 layouts, spacing, edge margin and corner sliders, colour and gradient backgrounds, seven shapes (1:1, 4:5, 9:16, 3:4, 16:9, 4:3, A4), drag and pinch to frame each picture, replace, remove, reorder, shuffle, undo and redo, export as JPEG, PNG or WebP up to 4096 px.
- Saving: Save, Save all and ZIP now save at once to Downloads/Pixonical, or to the folder chosen in Settings, Media and storage. No file picker opens. The old automatic copy to a chosen folder after each job is gone, so nothing is saved twice.
- Audio noise removal: it now starts on Voice focus (it started on Off, which did nothing). Voice focus tracks the main voice's pitch and keeps only its harmonics, turning down hiss, hum and other voices while it speaks, and the rest between words.
- Quick tools: every tool has a labelled button in its panel (Compress image, Convert image, Remove metadata, Compress video, Change frame rate, Convert audio, Remove noise and so on), not only the small icon in the top bar.
