package com.mediastudio.video.timeline

/** GLSL ES 2 programs used to compose timeline frames. */
internal object CompositorShaders {
    private const val PRECISION = """
        #ifdef GL_FRAGMENT_PRECISION_HIGH
        precision highp float;
        #else
        precision mediump float;
        #endif
    """

    const val QUAD_VERTEX = """
        attribute vec2 aPosition;
        attribute vec2 aTex;
        uniform mat4 uMatrix;
        varying vec2 vTex;
        void main() {
            gl_Position = vec4(aPosition, 0.0, 1.0);
            vTex = (uMatrix * vec4(aTex, 0.0, 1.0)).xy;
        }
    """

    const val SCREEN_VERTEX = """
        attribute vec2 aPosition;
        varying vec2 vUv;
        void main() {
            gl_Position = vec4(aPosition, 0.0, 1.0);
            vUv = aPosition * 0.5 + 0.5;
        }
    """

    private const val LAYER_BODY = """
        varying vec2 vTex;
        uniform sampler2D uLut;
        uniform float uGraded;
        uniform float uAlpha;
        vec3 grade(vec3 c) {
            c = clamp(c, 0.0, 1.0);
            float b = c.b * 32.0;
            float b0 = floor(b);
            float b1 = min(b0 + 1.0, 32.0);
            float y = (c.g * 32.0 + 0.5) / 33.0;
            vec3 low = texture2D(uLut, vec2((b0 * 33.0 + c.r * 32.0 + 0.5) / 1089.0, y)).rgb;
            vec3 high = texture2D(uLut, vec2((b1 * 33.0 + c.r * 32.0 + 0.5) / 1089.0, y)).rgb;
            return mix(low, high, b - b0);
        }
        void main() {
            vec4 c = texture2D(uSource, vTex);
            if (uGraded > 0.5 && c.a > 0.0) c.rgb = grade(c.rgb / c.a) * c.a;
            gl_FragColor = c * uAlpha;
        }
    """

    const val VIDEO_FRAGMENT = "#extension GL_OES_EGL_image_external : require\n" + PRECISION +
        "uniform samplerExternalOES uSource;\n" + LAYER_BODY

    const val PICTURE_FRAGMENT = PRECISION + "uniform sampler2D uSource;\n" + LAYER_BODY

    /** One direction of a blur, with an optional bright-parts filter. */
    const val BLUR_FRAGMENT = PRECISION + """
        varying vec2 vUv;
        uniform sampler2D uSource;
        uniform vec2 uStep;
        uniform float uThreshold;
        vec3 pick(vec2 at) {
            vec3 c = texture2D(uSource, at).rgb;
            if (uThreshold > 0.0) {
                float l = dot(c, vec3(0.2126, 0.7152, 0.0722));
                c *= clamp((l - uThreshold) / (1.0 - uThreshold), 0.0, 1.0);
            }
            return c;
        }
        void main() {
            vec3 sum = pick(vUv) * 0.1446;
            float weights[7];
            weights[0] = 0.1353; weights[1] = 0.1109; weights[2] = 0.0797; weights[3] = 0.0502;
            weights[4] = 0.0277; weights[5] = 0.0134; weights[6] = 0.0105;
            for (int i = 0; i < 7; i++) {
                vec2 d = uStep * float(i + 1);
                sum += (pick(vUv + d) + pick(vUv - d)) * weights[i];
            }
            gl_FragColor = vec4(sum, 1.0);
        }
    """

    /** uEffect is the ordinal of the picture effect, or -1 for none. */
    const val EFFECT_FRAGMENT = PRECISION + """
        varying vec2 vUv;
        uniform sampler2D uSource;
        uniform sampler2D uBlur;
        uniform int uEffect;
        uniform float uAmount;
        uniform float uTime;
        uniform vec2 uSize;
        uniform float uSharpen;
        uniform float uVignette;
        uniform float uGrain;
        uniform int uMode;
        uniform float uP0;
        uniform float uP1;
        uniform float uP2;
        uniform float uP3;
        uniform float uP4;
        uniform float uP5;

        float hash(vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }
        float luma(vec3 c) { return dot(c, vec3(0.2126, 0.7152, 0.0722)); }
        vec2 reflected(vec2 u) { return 1.0 - abs(mod(u, 2.0) - 1.0); }
        vec3 tex(vec2 u) { return texture2D(uSource, reflected(u)).rgb; }
        vec3 screen(vec3 a, vec3 b) { return 1.0 - (1.0 - a) * (1.0 - clamp(b, 0.0, 1.0)); }
        float bayer2(vec2 a) { a = floor(a); return fract(dot(a, vec2(0.5, a.y * 0.75))); }
        float bayer4(vec2 a) { return bayer2(0.5 * a) * 0.25 + bayer2(a); }

        // The colours of a limited palette, by brightness. i is the palette number of the CPU version.
        vec3 limited(float i, float l) {
            if (i < 1.5) {
                return l < 0.25 ? vec3(0.06, 0.22, 0.06) : l < 0.5 ? vec3(0.19, 0.38, 0.19) : l < 0.75 ? vec3(0.55, 0.67, 0.06) : vec3(0.61, 0.74, 0.06);
            } else if (i < 2.5) {
                return l < 0.25 ? vec3(0.0) : l < 0.5 ? vec3(0.33, 1.0, 1.0) : l < 0.75 ? vec3(1.0, 0.33, 1.0) : vec3(1.0);
            } else if (i < 3.5) {
                return l < 0.25 ? vec3(0.17, 0.11, 0.06) : l < 0.5 ? vec3(0.42, 0.29, 0.18) : l < 0.75 ? vec3(0.71, 0.55, 0.36) : vec3(0.95, 0.87, 0.71);
            } else if (i < 4.5) {
                return l < 0.5 ? vec3(0.118, 0.106, 0.227) : vec3(0.949, 0.941, 0.894);
            } else if (i < 5.5) {
                return vec3(floor(l * 4.0) / 3.0);
            }
            return l < 0.25 ? vec3(0.17, 0.06, 0.33) : l < 0.5 ? vec3(0.46, 0.59, 0.87) : l < 0.75 ? vec3(0.84, 0.42, 0.55) : vec3(1.0, 0.82, 0.54);
        }

        void main() {
            float unit = max(uSize.x, uSize.y) / 1000.0;
            vec2 px = vec2(vUv.x, 1.0 - vUv.y) * uSize;
            vec2 one = 1.0 / uSize;
            vec2 uv = vUv;
            float amount = uAmount;
            vec3 c;
            // Effects that move pixels choose where to read from first.
            if (uEffect == 20) {
                if (uv.x > 0.5) uv.x = mix(uv.x, 1.0 - uv.x, step(0.01, amount));
            } else if (uEffect >= 21 && uEffect <= 24) {
                vec2 centre = uSize * 0.5;
                vec2 d = vUv * uSize - centre;
                float r = length(d);
                float radius = min(uSize.x, uSize.y) * 0.5;
                if (uEffect == 21) {
                    float slice = 6.2831853 / (3.0 + floor(amount * 9.0 + 0.5));
                    float a = mod(atan(d.y, d.x + 0.0001), slice);
                    if (a > slice * 0.5) a = slice - a;
                    d = r * vec2(cos(a), sin(a));
                } else if (uEffect == 22 && r < radius) {
                    float t = 1.0 - r / radius;
                    float a = atan(d.y, d.x + 0.0001) - t * t * amount * 5.0;
                    d = r * vec2(cos(a), sin(a));
                } else if (uEffect == 23 && r < radius) {
                    float t = 1.0 - r / radius;
                    d *= 1.0 - amount * 0.65 * t * t;
                } else if (uEffect == 24) {
                    d.x += sin((1.0 - vUv.y) * 40.0 + uTime * 4.0) * uSize.x * 0.025 * amount;
                    d.y += sin(vUv.x * 30.0 + uTime * 3.0) * uSize.y * 0.012 * amount;
                }
                uv = (centre + d) * one;
            } else if (uEffect == 9) {
                float cell = max(2.0, floor(amount * 48.0 * unit + 0.5));
                vec2 pp = px;
                if (uMode == 3) pp.x += mod(floor(pp.y / cell), 2.0) * cell * 0.5;
                vec2 id = floor(pp / cell);
                vec2 centre = (id + 0.5) * cell;
                if (uMode == 3) centre.x -= mod(id.y, 2.0) * cell * 0.5;
                uv = vec2(centre.x * one.x, 1.0 - centre.y * one.y);
            } else if (uEffect == 10) {
                float cell = max(1.0, floor(amount * 8.0 * unit + 0.5));
                uv = (floor(uv * uSize / cell) + 0.5) * cell * one;
            }
            c = tex(uv);

            if (uEffect == 0) {
                c = texture2D(uBlur, vUv).rgb;
            } else if (uEffect == 1) {
                float jit = hash(px);
                if (uMode == 0) {
                    float a = uP0 * 0.0174533;
                    vec2 line = vec2(cos(a), -sin(a)) * amount * 0.14 * max(uSize.x, uSize.y) * one;
                    vec3 sum = vec3(0.0);
                    for (int i = 0; i < 17; i++) sum += tex(uv + line * ((float(i) + jit) / 16.0 - 0.5));
                    c = sum / 17.0;
                } else if (uMode == 1) {
                    vec2 mid = vec2(uP1, 1.0 - uP2);
                    vec3 sum = vec3(0.0);
                    for (int i = 0; i < 16; i++) sum += tex(mid + (uv - mid) * (1.0 - amount * 0.22 * (float(i) + jit) / 16.0));
                    c = sum / 16.0;
                } else if (uMode == 2) {
                    vec2 mid = vec2(uP1, 1.0 - uP2);
                    vec2 d = (uv - mid) * uSize;
                    vec3 sum = vec3(0.0);
                    for (int i = 0; i < 16; i++) {
                        float t = ((float(i) + jit) / 16.0 - 0.5) * amount * 0.35;
                        vec2 r = vec2(d.x * cos(t) - d.y * sin(t), d.x * sin(t) + d.y * cos(t));
                        sum += tex(mid + r * one);
                    }
                    c = sum / 16.0;
                } else {
                    float reach = amount * 0.3 / 12.0;
                    vec3 streak = vec3(0.0);
                    for (int i = -12; i <= 12; i++) {
                        vec3 s = tex(uv + vec2(float(i) * reach, 0.0));
                        streak += s * smoothstep(0.65, 0.9, luma(s));
                    }
                    streak /= 25.0;
                    vec3 drift = vec3(0.0);
                    for (int i = -3; i <= 3; i++) drift += tex(uv + vec2(float(i) * amount * 0.0027, 0.0));
                    drift /= 7.0;
                    c = screen(drift, streak * vec3(0.85, 0.95, 1.25) * uP3 * 2.6 * (0.4 + amount) * 4.0);
                }
            } else if (uEffect == 2) {
                c = mix(c, screen(c, texture2D(uBlur, vUv).rgb), min(1.0, amount * 1.2));
            } else if (uEffect == 3) {
                c = mix(c, screen(c, texture2D(uBlur, vUv).rgb), amount * 0.75);
            } else if (uEffect == 4) {
                float t = clamp((abs(1.0 - vUv.y - 0.55) - 0.12) / 0.25, 0.0, 1.0);
                c = mix(c, texture2D(uBlur, vUv).rgb, t);
            } else if (uEffect == 5) {
                float band = floor((1.0 - vUv.y) * 48.0);
                float tick = floor(uTime * 12.0);
                float strong = step(hash(vec2(band, tick)), amount * 0.45);
                float shift = strong * (hash(vec2(band, tick + 7.0)) - 0.5) * 0.22 * amount;
                float split = mix(0.006, 0.035, strong) * amount;
                vec2 at = vec2(fract(vUv.x + shift), vUv.y);
                c = vec3(tex(at + vec2(split, 0.0)).r, tex(at).g, tex(at - vec2(split, 0.0)).b);
            } else if (uEffect == 6) {
                float d = max(1.0, amount * 22.0 * unit) * one.x;
                c = vec3(tex(uv + vec2(d, 0.0)).r, c.g, tex(uv - vec2(d, 0.0)).b);
            } else if (uEffect == 7) {
                float t = 1.0 - vUv.y;
                float row = floor(px.y / max(1.0, 3.0 * unit));
                float tick = floor(uTime * 24.0);
                float slow = sin(t * 9.0 + uTime * 1.7) * 2.5 + sin(t * 31.0 + uTime * 3.0) * 1.2;
                float jit = (hash(vec2(row, tick)) - 0.5) * 3.0;
                float head = t > 0.9 ? pow((t - 0.9) / 0.1, 2.0) * 26.0 * (0.6 + hash(vec2(row, 3.0))) : 0.0;
                float sideways = (slow + jit + head) * uP3 * amount * unit * 2.2 * one.x;
                float band = 0.0;
                float bandShift = 0.0;
                for (int i = 0; i < 3; i++) {
                    float fi = float(i);
                    if (fi < uP0 * amount * 3.0 + 0.3) {
                        float top = fract(hash(vec2(fi, 1.0)) + uTime * (0.03 + 0.02 * fi));
                        float hgt = 0.01 + 0.03 * hash(vec2(fi, 2.0));
                        float inside = step(top, t) * step(t, top + hgt);
                        bandShift += inside * (hash(vec2(fi, 3.0)) - 0.5) * 0.18 * (0.4 + uP0 * amount);
                        band = max(band, inside);
                    }
                }
                vec2 at = uv + vec2(sideways + bandShift, 0.0);
                float bleed = uP2 * amount * 14.0 * unit * one.x;
                vec3 base = tex(at);
                vec3 chroma = vec3(0.0);
                for (int i = -2; i <= 2; i++) {
                    vec3 s = tex(at + vec2(float(i) * bleed * 0.5 - bleed * 0.4, 0.0));
                    chroma += s - vec3(luma(s));
                }
                c = vec3(luma(base)) + chroma / 5.0;
                float block = floor(t * 20.0);
                float glitchOn = step(hash(vec2(block, floor(uTime * 8.0))), uP4 * amount * 0.18);
                float glitchShift = (hash(vec2(block, floor(uTime * 8.0) + 5.0)) - 0.5) * 0.3 * uP4 * amount;
                float split = max(1.0, uP4 * amount * 10.0 * unit) * one.x;
                if (glitchOn > 0.5) {
                    c = vec3(tex(at + vec2(glitchShift + split, 0.0)).r, tex(at + vec2(glitchShift, 0.0)).g, tex(at + vec2(glitchShift - split, 0.0)).b);
                }
                c = mix(c, vec3(hash(px + fract(uTime) * 50.0)), band * (0.35 + 0.4 * uP1 * amount));
                c = mix(vec3(luma(c)), c, 1.0 - 0.22 * amount);
                c *= mod(row, 2.0) < 1.0 ? 1.0 - 0.22 * uP5 * amount : 1.0;
                c += (hash(floor(px / max(1.0, 1.3 * unit)) + fract(uTime) * 91.0) - 0.5) * 0.27 * uP1 * amount + 0.04 * amount;
            } else if (uEffect == 8) {
                float cell = max(3.0, floor(5.0 * unit + 0.5));
                float line = mod(px.y, cell) >= cell * 0.66 ? 1.0 - 0.65 * amount : 1.0 + 0.12 * amount;
                float phase = mod(floor(px.x * 3.0 / cell), 3.0);
                vec3 mask = vec3(1.0 - 0.1 * amount);
                if (phase < 0.5) mask.r = 1.0 + 0.22 * amount;
                else if (phase < 1.5) mask.g = 1.0 + 0.22 * amount;
                else mask.b = 1.0 + 0.22 * amount;
                vec2 n = vUv * 2.0 - 1.0;
                c *= line * (1.0 - 0.28 * amount * dot(n, n)) * mask;
            } else if (uEffect == 9) {
                float cell = max(2.0, floor(amount * 48.0 * unit + 0.5));
                vec2 pp = px;
                if (uMode == 3) pp.x += mod(floor(pp.y / cell), 2.0) * cell * 0.5;
                vec2 local = mod(pp, cell);
                float gap = uP0 * cell;
                if (uMode == 0) {
                    if (gap > 0.0 && (local.x < gap * 0.5 || local.y < gap * 0.5)) c *= 0.55;
                } else if (uMode == 2) {
                    float r = 0.5 * cell * (0.55 + 0.45 * luma(c)) * (1.0 - uP0 * 0.5);
                    if (length(local - 0.5 * cell) > r) c *= 0.12;
                } else {
                    float edge = max(1.0, gap);
                    float near = min(min(local.x, cell - local.x), min(local.y, cell - local.y));
                    if (near < edge * 0.5) c *= 0.45;
                    else if (local.x + local.y < cell * 0.5 && near < cell * 0.18) c = mix(c, vec3(1.0), 0.12);
                    else if (local.x + local.y > cell * 1.5 && near < cell * 0.18) c *= 0.88;
                }
                float l = luma(c);
                if (uP4 >= 0.5) l += (bayer4(floor(pp / cell)) - 0.5) * uP1 * 0.4;
                if (uP2 >= 0.5) c = limited(uP2, clamp(l, 0.0, 1.0));
                else if (uP3 >= 2.0) {
                    float steps = uP3 - 1.0;
                    c = floor(clamp(c + (l - luma(c)), 0.0, 1.0) * steps + 0.5) / steps;
                }
            } else if (uEffect == 10) {
                float cell = max(1.0, floor(amount * 8.0 * unit + 0.5));
                float on = step(bayer4(floor(px / cell)) + 0.03, luma(c));
                c = mix(vec3(0.118, 0.106, 0.227), vec3(0.949, 0.941, 0.894), on);
            } else if (uEffect == 11) {
                vec2 aspect = uSize / max(uSize.x, uSize.y);
                vec2 p = vec2(vUv.x, 1.0 - vUv.y);
                float drift = sin(uTime * 0.7) * 0.06;
                float a = max(0.0, 1.0 - length((p - vec2(0.0, 0.2 + drift)) * aspect) / 0.75);
                float b = max(0.0, 1.0 - length((p - vec2(1.0, 0.85 - drift)) * aspect) / 0.6);
                a = a * a * amount; b = b * b * amount;
                c = screen(c, vec3(a * 1.2 + b * 0.9, a * 0.55 + b * 0.2, a * 0.1 + b * 0.75));
            } else if (uEffect == 12) {
                float t = (vUv.x + 1.0 - vUv.y) * 0.5;
                float band = max(0.0, 1.0 - abs(t - 0.5 - sin(uTime * 0.6) * 0.25) * 2.4) * amount * 0.75;
                float hue = t * 2.6;
                vec3 rainbow = clamp(abs(fract(vec3(hue) + vec3(0.0, 0.667, 0.333)) * 6.0 - 3.0) - 1.0, 0.0, 1.0);
                c = screen(c, rainbow * band);
            } else if (uEffect == 13) {
                float cell = max(8.0, 90.0 * unit);
                vec2 id = floor(px / cell);
                float life = hash(id + 4.0);
                if (life < 0.12 + amount * 0.35) {
                    vec2 centre = (id + 0.5 + (vec2(hash(id), hash(id + 1.7)) - 0.5) * 0.3) * cell;
                    float twinkle = 0.5 + 0.5 * sin(uTime * 4.0 + life * 60.0);
                    float radius = cell * (0.2 + 0.2 * amount) * (0.4 + 0.6 * twinkle);
                    vec2 d = abs(px - centre) / radius;
                    float bright = smoothstep(0.35, 0.8, luma(tex(vec2(centre.x * one.x, 1.0 - centre.y * one.y))));
                    float star = max(0.0, 1.0 - sqrt(d.x) - sqrt(d.y));
                    float core = max(0.0, 0.35 - length(d)) * 2.0;
                    c = screen(c, vec3(min(1.0, star * 2.2 + core) * bright));
                }
            } else if (uEffect == 14) {
                float cell = max(4.0, 26.0 * unit);
                vec2 id = floor(px / cell);
                float tick = floor(uTime * 14.0);
                if (hash(id + tick * 13.1) < amount * 0.06) {
                    vec2 centre = (id + 0.25 + 0.5 * vec2(hash(id + tick), hash(id - tick))) * cell;
                    if (length(px - centre) < (0.5 + 2.5 * hash(id + 2.0)) * unit * 1.4) {
                        c = mix(c, hash(id + 5.0) < 0.7 ? vec3(0.96, 0.94, 0.88) : vec3(0.08), 0.65);
                    }
                }
                float scratch = floor(px.x / max(1.0, 2.0 * unit));
                if (hash(vec2(scratch, tick)) < amount * 0.003) c = mix(c, vec3(0.96, 0.94, 0.88), 0.5);
            } else if (uEffect == 15) {
                float cell = max(4.0, (6.0 + amount * 20.0) * unit);
                float cs = cos(0.35); float sn = sin(0.35);
                vec2 r = vec2(px.x * cs + px.y * sn, -px.x * sn + px.y * cs);
                vec2 mid = (floor(r / cell) + 0.5) * cell;
                vec2 back = vec2(mid.x * cs - mid.y * sn, mid.x * sn + mid.y * cs);
                vec3 s = tex(vec2(back.x * one.x, 1.0 - back.y * one.y));
                float radius = sqrt(max(0.0, 1.0 - luma(s))) * cell * 0.72;
                float ink = clamp(radius - length(r - mid) + 0.5, 0.0, 1.0);
                c = mix(vec3(0.97, 0.95, 0.91), s * 0.6, ink);
            } else if (uEffect == 16) {
                float levels = max(2.0, floor(9.0 - amount * 7.0 + 0.5));
                c = min(floor(c * levels) / (levels - 1.0), 1.0);
            } else if (uEffect >= 17 && uEffect <= 19) {
                vec2 d = one * max(1.0, 1.4 * unit);
                float a = luma(tex(uv + vec2(-d.x, d.y))); float b = luma(tex(uv + vec2(0.0, d.y)));
                float e = luma(tex(uv + vec2(d.x, d.y))); float f = luma(tex(uv + vec2(-d.x, 0.0)));
                float g = luma(tex(uv + vec2(d.x, 0.0))); float h = luma(tex(uv + vec2(-d.x, -d.y)));
                float i = luma(tex(uv + vec2(0.0, -d.y))); float j = luma(tex(uv + vec2(d.x, -d.y)));
                float gx = e + 2.0 * g + j - a - 2.0 * f - h;
                float gy = h + 2.0 * i + j - a - 2.0 * b - e;
                float edge = min(1.0, (abs(gx) + abs(gy)) * 0.5);
                vec3 outColor;
                if (uEffect == 17) outColor = vec3(clamp(1.0 - edge * 2.0, 0.0, 1.0) * 0.75 + luma(c) * 0.25);
                else if (uEffect == 18) outColor = c * edge * vec3(2.8, 2.8, 3.6) + c * vec3(0.1, 0.1, 0.14);
                else outColor = vec3(0.5 + (j - a));
                c = mix(c, outColor, amount);
            }

            if (uSharpen > 0.0) {
                vec2 d = one * max(1.0, 1.4 * unit);
                vec3 around = (tex(uv + vec2(d.x, 0.0)) + tex(uv - vec2(d.x, 0.0)) +
                    tex(uv + vec2(0.0, d.y)) + tex(uv - vec2(0.0, d.y))) * 0.25;
                c += (tex(uv) - around) * uSharpen * 1.6;
            }
            if (uVignette > 0.0) {
                vec2 n = vUv * 2.0 - 1.0;
                float t = clamp((length(n) - 0.5) / 0.85, 0.0, 1.0);
                c *= 1.0 - uVignette * 0.85 * t * t * (3.0 - 2.0 * t);
            }
            if (uGrain > 0.0) {
                vec2 cell = floor(px / max(1.0, 1.4 * unit));
                c += (hash(cell + fract(uTime * 7.31) * 91.0) - 0.5) * 0.27 * uGrain;
            }
            gl_FragColor = vec4(c, 1.0);
        }
    """

    /** uType is the ordinal of the transition. */
    const val TRANSITION_FRAGMENT = PRECISION + """
        varying vec2 vUv;
        uniform sampler2D uFrom;
        uniform sampler2D uTo;
        uniform int uType;
        uniform float uProgress;
        uniform vec2 uSize;

        float hash(float n) { return fract(sin(n * 127.1) * 43758.5453); }
        vec3 a(vec2 u) { return texture2D(uFrom, clamp(u, 0.0, 1.0)).rgb; }
        vec3 b(vec2 u) { return texture2D(uTo, clamp(u, 0.0, 1.0)).rgb; }

        void main() {
            float p = clamp(uProgress, 0.0, 1.0);
            float e = p * p * (3.0 - 2.0 * p);
            vec2 u = vUv;
            vec3 c;
            if (uType == 1) {
                c = p < 0.5 ? a(u) * (1.0 - p * 2.0) : b(u) * (p * 2.0 - 1.0);
            } else if (uType == 2) {
                c = p < 0.5 ? mix(a(u), vec3(1.0), p * 2.0) : mix(vec3(1.0), b(u), p * 2.0 - 1.0);
            } else if (uType == 3) {
                c = u.x < 1.0 - e ? a(u + vec2(e, 0.0)) : b(u - vec2(1.0 - e, 0.0));
            } else if (uType == 4) {
                c = u.x > e ? a(u - vec2(e, 0.0)) : b(u + vec2(1.0 - e, 0.0));
            } else if (uType == 5) {
                c = u.y > e ? a(u - vec2(0.0, e)) : b(u + vec2(0.0, 1.0 - e));
            } else if (uType == 6) {
                c = u.y < 1.0 - e ? a(u + vec2(0.0, e)) : b(u - vec2(0.0, 1.0 - e));
            } else if (uType >= 7 && uType <= 10) {
                float at = uType == 7 ? 1.0 - u.x : uType == 8 ? u.x : uType == 9 ? u.y : 1.0 - u.y;
                float edge = smoothstep(e * 1.04 - 0.04, e * 1.04, at);
                c = mix(b(u), a(u), edge);
            } else if (uType == 11) {
                vec2 d = u - 0.5;
                c = mix(a(d / (1.0 + e * 1.5) + 0.5), b(d / (0.6 + 0.4 * e) + 0.5), smoothstep(0.2, 0.9, p));
            } else if (uType == 12) {
                vec2 aspect = uSize / max(uSize.x, uSize.y);
                float far = length(aspect * 0.5);
                float r = length((u - 0.5) * aspect);
                c = mix(b(u), a(u), smoothstep(e * (far + 0.03) - 0.03, e * (far + 0.03), r));
            } else if (uType == 13) {
                vec2 d = (u - 0.5) * uSize;
                float angle = e * 6.2831853;
                float k = max(0.001, 1.0 - e);
                vec2 turned = mat2(cos(angle), -sin(angle), sin(angle), cos(angle)) * d / k;
                vec2 at = turned / uSize + 0.5;
                bool inside = at.x >= 0.0 && at.x <= 1.0 && at.y >= 0.0 && at.y <= 1.0;
                c = inside ? a(at) : b(u);
                if (inside) c = mix(c, b(u), smoothstep(0.75, 1.0, p));
            } else if (uType == 14) {
                float strength = 1.0 - abs(p * 2.0 - 1.0);
                float cell = max(1.0, strength * max(uSize.x, uSize.y) / 18.0);
                vec2 at = (floor(u * uSize / cell) + 0.5) * cell / uSize;
                c = p < 0.5 ? a(at) : b(at);
            } else if (uType == 15) {
                float band = floor(u.y * 24.0);
                float strength = 1.0 - abs(p * 2.0 - 1.0);
                float shift = (hash(band + floor(p * 14.0)) - 0.5) * 0.3 * strength;
                bool next = hash(band * 3.0 + 1.0) < p * 1.2 - 0.1;
                vec2 at = vec2(fract(u.x + shift), u.y);
                float split = 0.03 * strength;
                if (next) c = vec3(b(at + vec2(split, 0.0)).r, b(at).g, b(at - vec2(split, 0.0)).b);
                else c = vec3(a(at + vec2(split, 0.0)).r, a(at).g, a(at - vec2(split, 0.0)).b);
                if (p >= 0.999) c = b(u);
            } else if (uType == 16) {
                float radius = sin(p * 3.14159265) * 0.04;
                vec3 sum = vec3(0.0);
                for (int i = 0; i < 12; i++) {
                    float t = float(i) * 2.39996;
                    vec2 off = vec2(cos(t), sin(t)) * radius * sqrt((float(i) + 0.5) / 12.0);
                    sum += mix(a(u + off), b(u + off), e);
                }
                c = sum / 12.0;
            } else {
                c = mix(a(u), b(u), p);
            }
            gl_FragColor = vec4(c, 1.0);
        }
    """
}
