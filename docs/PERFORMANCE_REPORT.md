# Performance report — Pixonical 4.0.1

**Nothing was timed on an Android device.** Loading times, decoding, encoding, memory and battery
use are unmeasured. The figures below come from the platform-independent code on a 2-core desktop
computer and do not predict times on a phone.

## Measured on the desktop

Old means version 3 code. Median of 5 to 9 runs.

| Work | Old | New |
|---|---|---|
| Visualiser sound analysis, 4 minutes of sound | 341 ms | 229 ms |
| Waveform of an already decoded 4 minute file | 62 ms, after decoding | 18 ms of collecting, spread through decoding |
| Waveform of a file opened before | Full decode, then 62 ms | 2 ms, no decoding |
| Drawing 240 frames at 1280×720, 1 drawing thread | 924 ms | 1003 ms |
| Drawing 240 frames at 1280×720, 2 drawing threads | — | 511 ms |

The drawing test used the Java2D library in place of the Android canvas, without encoding. With one
thread the new arrangement is about 9% slower at drawing alone; in an export it can then draw while
the encoder works, but that gain was not measured.

## Causes found in version 3, and what changed

These changes are expected to help on a phone. By how much is unknown.

| Cause | Change |
|---|---|
| The audio decoder got one buffer per turn and waited after each | It fills and empties all available buffers and waits only when idle; the encoder does likewise |
| Waveform, playback and visualiser waited for the whole file to be decoded | Playback starts while decoding continues; the waveform fills in; the visualiser opens at once when the file states its length |
| Files were decoded one after another | Up to 3 at a time; work stops when nobody needs it |
| Reopening a file decoded it again for its waveform | Waveforms are saved in the app cache |
| Audio-to-video always encoded the sound again before drawing | AAC sound is copied unchanged; other formats are encoded while the sound is analysed |
| Video frames were drawn one at a time | Up to 3 drawing threads, delivered in order, with a memory limit |
| Each frame reallocated the graphics texture | The texture is reused |
| Sound analysis used one processor | Up to 6; results are identical |
| Reading video details opened the file three times | Twice |
| Timeline thumbnails were decoded at full size | Scaled while decoding on Android 8.1+ |
| Opening a photo rendered it twice | The comparison copy is made after the first change |

Export resolution, bit rates and encoders are unchanged. Hardware encoding with software fallback,
progress and cancel work as before in the code.

## Where waiting remains

- Export decodes each sound completely first.
- Speed changes that keep the pitch need the whole file before playback.
- Jumping far ahead in a file still being decoded waits until decoding gets there.
- Video export of edited timelines (decode, composite, encode) was not restructured.
- PDF, GIF and image tool processing were not changed for speed.

## Camera processing (desktop, new feature, no old figure)

Applying a look: median 22 ms for a 480×640 frame, about 810 ms for a 3000×4000 photo. The live
preview also runs on the processor and lowers its resolution (down to about 400 pixels) on slower
phones. Its frame rate on a phone was not measured.

## How to measure on your phone

With the same files in version 3 and 4, time with a stopwatch: opening a 5 minute song until the
waveform is complete and until play responds; reopening it; exporting a 1 minute 1080p visualiser;
opening a long video. Use a release build for fair figures.
