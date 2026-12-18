# Pixonical 4.2.0

## Fixes and changes
- Video Timing: new duration selector (window bar, 1/2/3/5/10 s or All, start and length steppers).
- History: compact rows with thumbnails.
- Home: Digicam is a plain option card.
- Digicam: shots appear in its gallery at once, full size is developed in the background on a separate
  low-priority pool; timer Off/3/5/10 s; Live mode removed; bulk select, save and delete.
- New default photo size is 5 MP (Full can still be chosen).
- Button stacks replaced by icon grids, segmented bars and sliders.
- Background removal is no longer automatic; tools are labelled icons.
- Noise reducer rewritten to track changing noise.
- Pink interface accent replaced by blue.
- About: developer link to https://github.com/aryalytical.

## Security and privacy
- No internet permission, network code, WebView or logging was found; backup is off.
- Fixed sharing from the Digicam gallery and from the camera review screen.
- MANAGE_EXTERNAL_STORAGE is still requested for the all-PDFs list. It is a broad permission.

## Size
- ARM only, code and resource shrinking, compressed native libraries, WebP wordmarks.
- Target is under 70 MB. Not yet measured.
