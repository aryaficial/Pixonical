package com.mediastudio.image.camera

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The camera looks as OpenGL ES 2 fragment programs. This file only describes the work, so that it
 * can be checked on a computer; the app runs it on the phone's graphics processor. The steps follow
 * [DigicamEngine]; grain is random in both and the simulated JPEG is left to the processor version.
 */
object GpuLook {
    /** Picture passed to [plan]. */
    const val INPUT = 0
    /** The colour tables of [tables]. */
    const val TABLES = 1
    /** The output of step n is texture FIRST + n. */
    const val FIRST = 2

    class Texture(val uniform: String, val id: Int, val nearest: Boolean = false)

    class Step(
        val fragment: String,
        val width: Int,
        val height: Int,
        val textures: List<Texture>,
        val uniforms: Map<String, FloatArray>,
    )

    const val VERTEX = """
attribute vec2 aPosition;
varying vec2 vUv;
void main() {
    vUv = aPosition * 0.5 + 0.5;
    gl_Position = vec4(aPosition, 0.0, 1.0);
}
"""

    private const val HEADER = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
varying vec2 vUv;
uniform sampler2D uImage;
"""

    /** Lens distortion, smoothing, temperature, hue and glow, at the picture's own size. */
    private const val ADJUST = HEADER + """
uniform vec2 uSize;
uniform vec3 uGain;
uniform float uSmooth;
uniform float uGlow;
uniform float uRadius;
uniform float uFisheye;

float skin(vec3 c) {
    float cb = 0.5 - 0.1687 * c.r - 0.3313 * c.g + 0.5 * c.b;
    float cr = 0.5 + 0.5 * c.r - 0.4187 * c.g - 0.0813 * c.b;
    return clamp((0.09 - abs(cb - 0.40)) / 0.03, 0.0, 1.0) * clamp((0.10 - abs(cr - 0.60)) / 0.03, 0.0, 1.0);
}

void main() {
    vec2 uv = vUv;
    float inside = 1.0;
    if (uFisheye > 0.0) {
        vec2 centre = (uSize - 1.0) * 0.5;
        float radius = length(centre);
        vec2 n = (vUv * uSize - 0.5 - centre) / radius;
        float scale = 1.0 + 0.9 * uFisheye * dot(n, n) * 2.0;
        vec2 at = centre + n * scale * radius * (1.0 - 0.12 * uFisheye);
        if (at.x < 0.0 || at.y < 0.0 || at.x > uSize.x - 1.0 || at.y > uSize.y - 1.0) inside = 0.0;
        uv = (at + 0.5) / uSize;
    }
    vec3 c = texture2D(uImage, uv).rgb;
    if (uSmooth > 0.0) {
        float s = skin(c);
        if (s > 0.0) {
            vec3 sum = c;
            float total = 1.0;
            vec2 d = vec2(uRadius) / uSize;
            for (int ring = 1; ring <= 2; ring++) {
                for (int k = 0; k < 8; k++) {
                    float a = float(k) * 0.7853981;
                    vec2 o = floor(vec2(cos(a), sin(a)) + 0.5);
                    vec3 n = texture2D(uImage, uv + o * d * float(ring)).rgb;
                    vec3 e = abs(n - c);
                    float w = max(0.0, 1.0 - (e.r + e.g + e.b) * 3.5);
                    sum += n * w;
                    total += w;
                }
            }
            c = mix(c, sum / total, uSmooth * s);
        }
    }
    c = min(c * uGain, 1.0);
    c += uGlow * 0.6 * c * (1.0 - c);
    gl_FragColor = vec4(c * inside, 1.0);
}
"""

    /** Area average down to the size the camera's small sensor resolves. */
    private const val SHRINK = HEADER + """
uniform vec2 uCell;
void main() {
    vec3 sum = vec3(0.0);
    for (int y = 0; y < 4; y++) {
        for (int x = 0; x < 4; x++) {
            vec2 o = (vec2(float(x), float(y)) + 0.5) / 4.0 - 0.5;
            sum += texture2D(uImage, vUv + o * uCell).rgb;
        }
    }
    gl_FragColor = vec4(sum / 16.0, 1.0);
}
"""

    private const val LOOK = HEADER + """
uniform sampler2D uTables;
uniform vec2 uSize;
uniform float uSoften;
uniform float uSoftRadius;
uniform float uAberration;
uniform float uVignette;
uniform float uFlash;
uniform float uSharpen;
uniform float uSharpRadius;
uniform float uBloom;
uniform float uSaturation;
uniform float uSky;
uniform float uFoliage;
uniform float uRed;
uniform float uNoise;
uniform float uTexture;
uniform float uChroma;
uniform float uShadowNoise;
uniform float uCell;
uniform float uSeed;
uniform float uLevels;
uniform float uSmear;
uniform float uFringe;
uniform float uBleed;
uniform float uSmudge;
uniform float uBlocks;
uniform float uBlock;

vec3 around(vec2 uv, float radius) {
    vec2 d = vec2(radius) / uSize;
    vec3 sum = texture2D(uImage, uv).rgb * 4.0;
    sum += (texture2D(uImage, uv + vec2(d.x, 0.0)).rgb + texture2D(uImage, uv - vec2(d.x, 0.0)).rgb
        + texture2D(uImage, uv + vec2(0.0, d.y)).rgb + texture2D(uImage, uv - vec2(0.0, d.y)).rgb) * 2.0;
    sum += texture2D(uImage, uv + d).rgb + texture2D(uImage, uv - d).rgb
        + texture2D(uImage, uv + vec2(d.x, -d.y)).rgb + texture2D(uImage, uv + vec2(-d.x, d.y)).rgb;
    return sum / 16.0;
}

vec3 table(vec3 v, float row) {
    vec3 at = (clamp(v, 0.0, 1.0) * 255.0 + 0.5) / 256.0;
    return vec3(
        texture2D(uTables, vec2(at.r, row)).r,
        texture2D(uTables, vec2(at.g, row)).g,
        texture2D(uTables, vec2(at.b, row)).b);
}

float luma(vec3 c) { return dot(c, vec3(0.30078, 0.58594, 0.11328)); }

float hash(vec2 p, float seed) {
    vec3 q = fract(vec3(p.xyx) * 0.1031 + seed * 0.0137);
    q += dot(q, q.yzx + 33.33);
    return fract((q.x + q.y) * q.z);
}

void main() {
    vec2 pixel = vUv * uSize - 0.5;
    vec2 centre = (uSize - 1.0) * 0.5;
    vec2 off = pixel - centre;
    float r2 = dot(off, off) / max(1.0, dot(centre, centre));

    vec3 c = texture2D(uImage, vUv).rgb;
    if (uSoften > 0.0) c = mix(c, around(vUv, uSoftRadius), uSoften);
    vec3 base = c;
    if (uAberration > 0.0 || uFringe > 0.0) {
        vec2 move = off * uAberration * 0.006 * r2 / uSize;
        if (uFringe > 0.0) {
            // Purple fringes: the colours part along the direction in which the picture gets brighter.
            vec2 px = 1.0 / uSize;
            float gx = luma(texture2D(uImage, vUv + vec2(px.x, 0.0)).rgb) - luma(texture2D(uImage, vUv - vec2(px.x, 0.0)).rgb);
            float gy = luma(texture2D(uImage, vUv + vec2(0.0, px.y)).rgb) - luma(texture2D(uImage, vUv - vec2(0.0, px.y)).rgb);
            float m = length(vec2(gx, gy));
            move += vec2(gx, gy) / max(m, 0.02) * px * uFringe * 1.7 * smoothstep(0.03, 0.22, m);
        }
        c.r = texture2D(uImage, vUv - move).r;
        c.b = texture2D(uImage, vUv + move).b;
    }
    float light = 1.0 - uVignette * 0.7 * r2 * sqrt(r2);
    if (uFlash > 0.0) {
        // A flash lights what is near and dim; sky and lamps that are bright already are far, and stay as they are.
        float near = 1.0 - smoothstep(0.5, 0.85, luma(base));
        light *= 1.0 + uFlash * (0.55 * exp(-r2 * 3.2) * near - 0.6 * r2 * (0.4 + 0.6 * near));
    }
    c = min(c * max(0.0, light), 1.0);

    if (uSmear > 0.0) {
        // Charge spilling down a CCD column from very bright spots draws a faint pale streak above and below them.
        float streak = 0.0;
        for (int k = 1; k <= 5; k++) {
            float d = float(k) * float(k) / 25.0 * 0.5;
            float fall = 1.6 / (1.0 + float(k) * 0.6);
            streak += (max(0.0, luma(texture2D(uImage, vUv + vec2(0.0, d)).rgb) - 0.93)
                + max(0.0, luma(texture2D(uImage, vUv - vec2(0.0, d)).rgb) - 0.93)) * fall;
        }
        c += vec3(1.0, 0.86, 1.0) * min(streak * uSmear * 1.1, 0.6);
    }
    c = table(c, 0.25);
    float sat = 1.0 + uSaturation;
    if (uSky != 0.0) {
        float blue = min(0.376, c.b - max(c.r, c.g));
        if (blue > 0.0) {
            sat += uSky * blue * 1.333;
            c.r -= uSky * blue * 0.125;
        }
    }
    if (uFoliage != 0.0) {
        float green = min(0.376, c.g - max(c.r, c.b));
        if (green > 0.0) {
            c.r += uFoliage * green * 0.5;
            c.b -= uFoliage * green * 0.25;
        }
    }
    if (uRed != 0.0) {
        float warm = min(0.376, c.r - max(c.g, c.b));
        if (warm > 0.0) sat += uRed * warm;
    }
    float l = luma(c);
    c = table(vec3(l) + (c - vec3(l)) * max(0.0, sat), 0.75);
    // One wide blur serves both the colour bleed and the smudge; a second blur at the sharpening radius serves
    // the sharpening and the JPEG edge noise. Each is read once, however many effects use it.
    vec3 wide = vec3(0.0);
    if (uBleed > 0.0 || uSmudge > 0.0) wide = around(vUv, 2.5);
    vec3 fine = vec3(0.0);
    if (uSharpen > 0.0 || uBlocks > 0.0) fine = around(vUv, uSharpRadius);
    if (uBleed > 0.0) {
        // Colour is stored at half the detail of brightness, so it spreads over edges.
        c += ((wide - vec3(luma(wide))) - (base - vec3(luma(base)))) * uBleed;
    }
    if (uSmudge > 0.0) {
        // Noise reduction wipes dark, flat detail into a smear.
        vec3 wipe = wide - base;
        float quiet = 1.0 - smoothstep(0.02, 0.12, abs(luma(wipe)));
        float dark = 1.0 - smoothstep(0.15, 0.65, luma(c));
        c += wipe * quiet * (0.35 + 0.65 * dark) * uSmudge;
    }

    if (uBloom > 0.0) {
        vec3 glow = vec3(0.0);
        float reach = max(uSize.x, uSize.y) / 60.0;
        for (int k = 0; k < 8; k++) {
            float a = float(k) * 0.7853982;
            float far = (k - 2 * (k / 2) == 0) ? 1.0 : 2.2;
            vec3 s = texture2D(uImage, vUv + vec2(cos(a), sin(a)) * reach * far / uSize).rgb;
            glow += s * max(0.0, luma(s) - 0.588) * 2.43;
        }
        glow = min(glow / 8.0 * uBloom * 0.86, 1.0);
        c = c + (1.0 - c) * glow;
    }
    if (uSharpen > 0.0) c += vec3(luma(base - fine) * uSharpen);

    if (uNoise > 0.0 || uChroma > 0.0) {
        vec2 at = floor(vUv * uSize);
        float level = clamp(luma(c), 0.0, 1.0);
        float dark = 1.0 - level;
        float weight = (1.0 - uShadowNoise) + uShadowNoise * (0.25 + 1.5 * dark * dark);
        vec2 g = floor(at / uCell);
        float d = (hash(g, uSeed) + hash(g, uSeed + 7.0) - 1.0) * uNoise * weight * (42.0 / 255.0);
        c += vec3(d);
        float amount = uChroma * 34.0 * (0.35 + 1.1 * dark * dark) / 255.0;
        vec2 m = floor(at / (uCell * 2.2));
        float u = (hash(m, uSeed + 17.0) - 0.5) * amount * 2.0;
        float v = (hash(m, uSeed + 31.0) - 0.5) * amount * 2.0;
        c += vec3(u, -(u + v) * 0.5, v);
    }
    if (uNoise > 0.0 || uBlocks > 0.0 || uSmear > 0.0) {
        // Texture of a real sensor: a fine per-pixel grain strongest in the midtones, colour speckle, the faint
        // row banding of a CCD readout, and the buzzing "mosquito" noise a JPEG leaves round hard edges.
        vec2 at1 = floor(vUv * uSize);
        float lv = clamp(luma(c), 0.0, 1.0);
        float mids = 0.5 + 4.0 * lv * (1.0 - lv);
        float speck = hash(at1, uSeed + 3.0) + hash(at1, uSeed + 11.0) - 1.0;
        c += vec3(speck) * (0.004 + uNoise * 0.05) * mids;
        c += vec3(hash(at1, uSeed + 5.0) - 0.5, hash(at1, uSeed + 9.0) - 0.5, hash(at1, uSeed + 13.0) - 0.5)
            * (0.002 + uChroma * 0.04 + uNoise * 0.01);
        if (uSmear > 0.0) c += vec3((hash(vec2(0.0, at1.y), uSeed + 21.0) - 0.5) * 0.006 * uSmear);
        if (uBlocks > 0.0) {
            float edge = abs(luma(base - fine));
            c += vec3(hash(at1, uSeed + 27.0) - 0.5) * smoothstep(0.02, 0.2, edge) * 0.08 * uBlocks;
        }
    }
    if (uTexture > 0.0) {
        // Clumpy grain made of two sizes, strongest in the midtones, with colour speckle and sparse dust.
        float cellSize = max(1.0, uCell);
        vec2 fineCell = floor(vUv * uSize / (cellSize * 0.9));
        vec2 clumpCell = floor(vUv * uSize / (cellSize * 2.8));
        float fine = hash(fineCell, uSeed + 41.0) + hash(fineCell, uSeed + 43.0) - 1.0;
        float clump = hash(clumpCell, uSeed + 47.0) - 0.5;
        float lt = clamp(luma(c), 0.0, 1.0);
        float body = 0.35 + 4.0 * lt * (1.0 - lt) * 1.6;
        c += vec3(fine * 0.8 + clump * 0.6) * uTexture * 0.17 * body;
        c += vec3(hash(fineCell, uSeed + 51.0) - 0.5, hash(fineCell, uSeed + 53.0) - 0.5, hash(fineCell, uSeed + 57.0) - 0.5) * uTexture * 0.07;
        float dustSize = max(7.0, cellSize * 5.0);
        vec2 dustCell = floor(vUv * uSize / dustSize);
        if (hash(dustCell, uSeed + 61.0) > 0.9975) {
            vec2 spot = (dustCell + vec2(hash(dustCell, uSeed + 63.0), hash(dustCell, uSeed + 65.0))) * dustSize;
            float near = smoothstep(cellSize * 1.6, cellSize * 0.4, length(vUv * uSize - spot));
            float lightSpeck = hash(dustCell, uSeed + 67.0) > 0.5 ? 0.9 : 0.06;
            c = mix(c, vec3(lightSpeck), near * 0.55 * uTexture);
        }
    }
    if (uBlocks > 0.0) {
        // JPEG: every 8 by 8 block keeps a rounded average of its brightness and an even coarser colour.
        vec2 cell = floor(vUv * uSize / uBlock);
        vec2 mid = (cell + 0.5) * uBlock / uSize;
        vec2 q = vec2(uBlock * 0.25) / uSize;
        vec3 m = (texture2D(uImage, mid + q).rgb + texture2D(uImage, mid - q).rgb
            + texture2D(uImage, mid + vec2(q.x, -q.y)).rgb + texture2D(uImage, mid + vec2(-q.x, q.y)).rgb) * 0.25;
        float lm = luma(m);
        float step1 = 0.005 + 0.016 * uBlocks;
        float err = floor(lm / step1 + 0.5) * step1 - lm;
        vec3 chroma = m - vec3(lm);
        c += vec3(err) * 0.7 + (chroma - (base - vec3(luma(base)))) * 0.45 * uBlocks;
    }
    c = clamp(c, 0.0, 1.0);
    if (uLevels > 1.5) c = floor(c * (uLevels - 1.0) + 0.5) / (uLevels - 1.0);
    gl_FragColor = vec4(c, 1.0);
}
"""

    /** Back to full size, mixed with the untouched picture when the strength is below 1. */
    private const val FINISH = HEADER + """
uniform sampler2D uLook;
uniform float uStrength;
void main() {
    vec3 styled = texture2D(uLook, vUv).rgb;
    gl_FragColor = vec4(mix(texture2D(uImage, vUv).rgb, styled, uStrength), 1.0);
}
"""

    /** The bright parts of the picture, averaged down to the small layer; uHalf is half a layer texel in picture units. */
    private const val LIGHT_MASK = HEADER + """
uniform float uKnee;
uniform vec2 uHalf;
float lum(vec3 c) { return dot(c, vec3(0.299, 0.587, 0.114)); }
vec3 part(vec2 at) {
    vec3 c = texture2D(uImage, at).rgb;
    return c * smoothstep(uKnee - 0.12, uKnee + 0.12, lum(c));
}
void main() {
    vec3 sum = part(vUv + vec2(-uHalf.x, -uHalf.y)) + part(vUv + vec2(uHalf.x, -uHalf.y))
        + part(vUv + vec2(-uHalf.x, uHalf.y)) + part(vUv + vec2(uHalf.x, uHalf.y));
    gl_FragColor = vec4(sum * 0.25, 1.0);
}
"""

    /** One direction of a nine point gaussian; uStep is the distance between points in picture units. */
    private const val LIGHT_BLUR = HEADER + """
uniform vec2 uStep;
void main() {
    vec3 sum = texture2D(uImage, vUv).rgb * 0.227027;
    sum += (texture2D(uImage, vUv + uStep).rgb + texture2D(uImage, vUv - uStep).rgb) * 0.1945946;
    sum += (texture2D(uImage, vUv + uStep * 2.0).rgb + texture2D(uImage, vUv - uStep * 2.0).rgb) * 0.1216216;
    sum += (texture2D(uImage, vUv + uStep * 3.0).rgb + texture2D(uImage, vUv - uStep * 3.0).rgb) * 0.054054;
    sum += (texture2D(uImage, vUv + uStep * 4.0).rgb + texture2D(uImage, vUv - uStep * 4.0).rgb) * 0.016216;
    gl_FragColor = vec4(sum, 1.0);
}
"""

    /** How bright each part is, averaged down to the small layer. */
    private const val LIGHT_LUMA = HEADER + """
uniform vec2 uHalf;
float lum(vec2 at) { return dot(texture2D(uImage, at).rgb, vec3(0.299, 0.587, 0.114)); }
void main() {
    float l = (lum(vUv + vec2(-uHalf.x, -uHalf.y)) + lum(vUv + vec2(uHalf.x, -uHalf.y))
        + lum(vUv + vec2(-uHalf.x, uHalf.y)) + lum(vUv + vec2(uHalf.x, uHalf.y))) * 0.25;
    gl_FragColor = vec4(vec3(l), 1.0);
}
"""

    /** The edges of what is bright, as light: uImage is the blurred brightness, uTexel one texel. */
    private const val LIGHT_EDGE = HEADER + """
uniform vec2 uTexel;
void main() {
    float gx = texture2D(uImage, vUv + vec2(uTexel.x, 0.0)).r - texture2D(uImage, vUv - vec2(uTexel.x, 0.0)).r;
    float gy = texture2D(uImage, vUv + vec2(0.0, uTexel.y)).r - texture2D(uImage, vUv - vec2(0.0, uTexel.y)).r;
    float lit = smoothstep(0.08, 0.5, texture2D(uImage, vUv).r);
    float e = length(vec2(gx, gy)) * 9.0 * lit;
    gl_FragColor = vec4(vec3(1.0, 0.93, 0.82) * e, 1.0);
}
"""

    /** The effect itself, on the small layer: the same formulas as [LightFx]. uImage holds the bright parts. */
    private const val LIGHT_LAYER = HEADER + """
uniform float uKind;
uniform float uAspect;
uniform float uPhase;
uniform float uPeak;
uniform vec4 uS0;
uniform vec4 uS1;
uniform vec4 uC0;
uniform vec4 uC1;

vec3 rays(vec4 s, vec4 c) {
    if (s.z <= 0.0) return vec3(0.0);
    vec2 dir = vec2(s.x - vUv.x, s.y - vUv.y);
    float dist = length(vec2(dir.x * uAspect, dir.y));
    vec3 sum = vec3(0.0);
    float weight = 1.0;
    for (int n = 0; n < 24; n++) {
        float t = float(n) / 24.0 * 0.97;
        sum += texture2D(uImage, vUv + dir * t).rgb * weight;
        weight *= 0.955;
    }
    float fall = exp(-dist * 1.2);
    float core = 0.4 * exp(-dist * dist * 40.0);
    return (sum * 0.11 * (vec3(0.5) + 0.5 * c.rgb) * fall + c.rgb * core) * s.z;
}

vec3 leak(vec4 s, vec4 c) {
    if (s.z <= 0.0) return vec3(0.0);
    float toLeft = s.x;
    float toRight = 1.0 - s.x;
    float toTop = s.y;
    float toBottom = 1.0 - s.y;
    float side = min(min(toLeft, toRight), min(toTop, toBottom));
    bool vertical = side == toLeft || side == toRight;
    float ex = side == toLeft ? 0.0 : (side == toRight ? 1.0 : s.x);
    float ey = side == toTop ? 0.0 : (side == toBottom ? 1.0 : s.y);
    vec2 d = vec2((vUv.x - ex) * uAspect, vUv.y - ey);
    float dd = length(d);
    float along = vertical ? vUv.y : vUv.x;
    float streak = 0.7 + 0.3 * sin(along * 15.0 + 6.2831853 * uPhase);
    float body = exp(-dd * dd * 3.0) * streak * s.z;
    vec3 col = mix(vec3(1.0, 0.5, 0.12), vec3(1.0, 0.12, 0.2), clamp(dd * 2.2, 0.0, 1.0));
    return col * (body * 1.25);
}

void main() {
    vec3 o = vec3(0.0);
    if (uKind < 1.5) {
        o = texture2D(uImage, vUv).rgb * vec3(1.35, 0.95, 0.7) * 3.2;
    } else if (uKind < 2.5) {
        o = texture2D(uImage, vUv).rgb * vec3(0.7, 0.85, 1.3) * 3.6;
    } else if (uKind < 3.5) {
        o = rays(uS0, uC0) + rays(uS1, uC1);
    } else if (uKind < 4.5) {
        o = leak(uS0, uC0);
    }
    gl_FragColor = vec4(o, 1.0);
}
"""

    /** Screens the small layer, enlarged, over the picture. */
    private const val LIGHT_ADD = HEADER + """
uniform sampler2D uLayer;
uniform float uAmount;
void main() {
    vec3 base = texture2D(uImage, vUv).rgb;
    vec3 l = clamp(texture2D(uLayer, vUv).rgb * uAmount, 0.0, 1.0);
    gl_FragColor = vec4(vec3(1.0) - (vec3(1.0) - base) * (vec3(1.0) - l), 1.0);
}
"""

    /** 256 by 2 RGBA bytes: levels and white balance in the first row, toning in the second. */
    fun tables(look: DigicamLook): ByteArray {
        val rows = arrayOf(DigicamEngine.toneTables(look), DigicamEngine.finishTables(look))
        val out = ByteArray(256 * 2 * 4)
        rows.forEachIndexed { row, tables ->
            for (i in 0 until 256) {
                val at = (row * 256 + i) * 4
                for (c in 0 until 3) out[at + c] = tables[c][i].toByte()
                out[at + 3] = -1
            }
        }
        return out
    }

    /**
     * The steps that turn a [width] by [height] picture into the camera's. Empty means unchanged. The light
     * effect, when [light] is not off, is the last step.
     */
    fun plan(
        look: DigicamLook, strength: Float, adjust: Adjust, fisheye: Boolean,
        width: Int, height: Int, seed: Int,
        light: LightKind = LightKind.OFF, lightScene: LightScene = LightScene(), lightAmount: Float = 0f, lightPhase: Float = 0f,
    ): List<Step> {
        val steps = ArrayList<Step>(planLook(look, strength, adjust, fisheye, width, height, seed))
        if (light == LightKind.OFF || lightAmount <= 0f) return steps
        val picture = if (steps.isEmpty()) INPUT else FIRST + steps.size - 1
        val (lw, lh) = LightFx.layerSize(width, height)
        val un = LightFx.uniforms(light, lightScene, lightAmount, lightPhase, width, height)
        val half = floatArrayOf(0.5f / lw, 0.5f / lh)
        fun add(step: Step): Int {
            steps.add(step)
            return FIRST + steps.size - 1
        }
        fun small(fragment: String, from: Int, extra: Map<String, FloatArray>) =
            add(Step(fragment, lw, lh, listOf(Texture("uImage", from)), extra))
        fun blur(from: Int, step: Float, horizontal: Boolean) =
            small(LIGHT_BLUR, from, mapOf("uStep" to if (horizontal) floatArrayOf(step / lw, 0f) else floatArrayOf(0f, step / lh)))
        fun twice(from: Int, step: Float) = blur(blur(from, step, true), step, false)
        val layer: Int
        when (light) {
            LightKind.GLOW -> {
                val mask = small(LIGHT_MASK, picture, mapOf("uKnee" to un["uKnee"]!!, "uHalf" to half))
                layer = small(LIGHT_LAYER, twice(twice(twice(mask, 1.5f), 4f), 8f), un)
            }
            LightKind.STREAK -> {
                var m = small(LIGHT_MASK, picture, mapOf("uKnee" to un["uKnee"]!!, "uHalf" to half))
                for (s in floatArrayOf(2f, 5f, 10f, 20f)) m = blur(m, s, true)
                m = blur(m, 1.2f, false)
                layer = small(LIGHT_LAYER, m, un)
            }
            LightKind.RAYS ->
                layer = small(LIGHT_LAYER, small(LIGHT_MASK, picture, mapOf("uKnee" to un["uKnee"]!!, "uHalf" to half)), un)
            LightKind.LEAK -> layer = small(LIGHT_LAYER, picture, un)
            else -> layer = -1
        }
        if (layer < 0) return steps
        steps.add(
            Step(
                LIGHT_ADD, width, height, listOf(Texture("uImage", picture), Texture("uLayer", layer)),
                mapOf("uAmount" to floatArrayOf(lightAmount)),
            ),
        )
        return steps
    }

    private fun planLook(
        raw: DigicamLook, strength: Float, adjust: Adjust, fisheye: Boolean,
        width: Int, height: Int, seed: Int,
    ): List<Step> {
        val look = raw.tamed()
        val steps = ArrayList<Step>()
        fun add(step: Step): Int {
            steps.add(step)
            return FIRST + steps.size - 1
        }
        fun f(vararg v: Float) = floatArrayOf(*v)
        val full = f(width.toFloat(), height.toFloat())

        var picture = INPUT
        if (fisheye || !adjust.neutral) {
            picture = add(
                Step(
                    ADJUST, width, height, listOf(Texture("uImage", INPUT)),
                    mapOf(
                        "uSize" to full, "uGain" to adjust.gains(), "uSmooth" to f(adjust.smooth),
                        "uGlow" to f(adjust.glow), "uRadius" to f(adjust.radius(width, height)),
                        "uFisheye" to f(if (fisheye) 0.8f else 0f),
                    ),
                ),
            )
        }
        val amount = strength.coerceIn(0f, 1f)
        if (amount <= 0f) return steps

        val long = max(width, height)
        val reduce = look.resolution in 1 until long
        val w = if (reduce) max(2, (width.toLong() * look.resolution / long).toInt()) else width
        val h = if (reduce) max(2, (height.toLong() * look.resolution / long).toInt()) else height
        val sensor = if (!reduce) picture else add(
            Step(SHRINK, w, h, listOf(Texture("uImage", picture)), mapOf("uCell" to f(1f / w, 1f / h))),
        )
        val scale = max(w, h) / 1600f
        val detail = if (reduce) max(scale, look.resolution / 1600f) else scale
        val grain = look.grain * detail
        val fade = if (grain < 1f) kotlin.math.sqrt(max(0.1f, grain)) else 1f
        val radius = look.halo * detail
        val styled = add(
            Step(
                LOOK, w, h, listOf(Texture("uImage", sensor), Texture("uTables", TABLES)),
                mapOf(
                    "uSize" to f(w.toFloat(), h.toFloat()),
                    "uSoften" to f(look.soften * min(1f, 2.2f * scale)),
                    "uSoftRadius" to f(max(1f, (2.2f * scale).roundToInt().toFloat())),
                    "uAberration" to f(look.aberration), "uVignette" to f(look.vignette), "uFlash" to f(look.flash),
                    "uSharpen" to f(look.sharpen * min(1f, max(0.35f, radius)) * 0.78f),
                    "uSharpRadius" to f(max(1f, radius.roundToInt().toFloat())),
                    "uBloom" to f(look.bloom), "uSaturation" to f(look.saturation),
                    "uSky" to f(look.sky), "uFoliage" to f(look.foliage), "uRed" to f(look.redPop),
                    "uNoise" to f(look.noise * fade), "uTexture" to f(look.texture * min(1f, 0.55f + fade * 0.5f)), "uChroma" to f(look.chroma * fade),
                    "uShadowNoise" to f(look.shadowNoise), "uCell" to f(max(1.4f, grain * 1.25f)),
                    "uSeed" to f((seed and 255).toFloat()),
                    "uLevels" to f(if (look.levels in 2..255) look.levels.toFloat() else 0f),
                    "uSmear" to f(look.smear), "uFringe" to f(look.fringe * min(1f, max(0.5f, detail))),
                    "uBleed" to f(look.bleed), "uSmudge" to f(look.smudge), "uBlocks" to f(look.blocks),
                    "uBlock" to f(max(3f, 8f * max(w, h) / (if (look.resolution > 0) look.resolution else 1600).toFloat())),
                ),
            ),
        )
        if (reduce || amount < 1f) {
            add(
                Step(
                    FINISH, width, height,
                    listOf(Texture("uImage", picture), Texture("uLook", styled, nearest = reduce && look.blocky)),
                    mapOf("uStrength" to f(amount)),
                ),
            )
        }
        return steps
    }
}
