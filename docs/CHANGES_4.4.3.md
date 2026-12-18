# Changes in 4.4.3

- **Sound effects** removed from the audio and video editors (entry points and panels). The generator code stays in the audio engine, unused.
- **Draw panel** redesigned: a Brush / Shapes switch, icon tiles, then colour, width and opacity. Shapes are now objects: drag to draw, then move, turn, resize, restyle (type, fill, colour, line width) or delete them like any layer.
- **Blast and Rim light** now work on the main subject only. A coarse subject finder (no model; colour models of the middle versus the edges, patch joined to the middle) is refined to the real edge on the GPU. Blast burns out only the subject and lets a glow spill; Rim lights only the outline, leaning toward the brightest light. With no clear subject (landscapes, objects, flat scenes) the effect does nothing instead of lighting the surroundings.
- **Glow, Streak, Rays, Leak** are much stronger and wider; Rays and Leak work even when no light source is found.
- **Camera speed with borders/light**: the border/date picture was converted pixel by pixel on the graphics thread and repainted whenever the adaptive picture size changed. It is now painted at a fixed size, converted on its own thread and uploaded in place.
- **Digicam gallery**: pinch to zoom up to 6x, drag to pan, double tap to zoom in/out, for photos and for videos while they play (videos now play on a texture view so they can be scaled).

Not verified: no Android build, nothing run on a phone. Shaders checked on a software GPU with your reference photos.
