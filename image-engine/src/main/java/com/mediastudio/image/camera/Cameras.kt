package com.mediastudio.image.camera

/** What a camera looks like, which decides its icon. */
enum class Body { RANGEFINDER, HANDYCAM, DV, CANDYBAR, SLAB, FLIP, FILM_COMPACT, COMPACT, DISPOSABLE, PREMIUM, INSTANT, SUPER8, WEBCAM, SLR, QWERTY, VIEWER }

/**
 * One camera of the catalogue: a name, a body and a look, with only the options that belong to it.
 * The recipes imitate the character of a kind of camera; they are not made by or endorsed by any maker.
 */
data class DigicamCamera(
    val id: String,
    val name: String,
    val body: Body,
    val look: DigicamLook,
    /** The camera prints a date on its pictures. */
    val dateStamp: Boolean,
    val borders: List<BorderStyle>,
    val defaultBorder: BorderStyle = BorderStyle.NONE,
    val fisheye: Boolean = false,
    /** Records video as well as photos. */
    val video: Boolean = false,
    /** The light effect the camera starts with; every camera can use any of them. */
    val light: LightKind = LightKind.OFF,
    /** How strong that effect starts out. */
    val lightAmount: Float = 0.7f,
)

object Cameras {
    private val every = BorderStyle.entries.toList()
    private val D = LookGroup.DAY
    private val I = LookGroup.INDOOR
    private val F = LookGroup.FLASH
    private val N = LookGroup.NIGHT
    private val P = LookGroup.PARTY
    private val B = LookGroup.BOOTH
    private val H = LookGroup.PHONE
    private val E = LookGroup.ERA

    /**
     * Every camera is written out in full so that each has its own colour, contrast, grain and light: teal and
     * green casts, amber film, cool blues, magenta flash, black and white, posterised phones and so on.
     */
    private val made: List<DigicamCamera> = listOf(
        DigicamCamera("fujix", "FUJI-X", Body.RANGEFINDER, DigicamLook("fujix", "FUJI-X", D, contrast = 0.3f, saturation = -0.22f, warmth = -0.05f, tint = -0.12f,
            black = 6, white = 244, lift = 6, shadows = Tone(-5, 2, 7), highlights = Tone(5, 3, -3), sharpen = 0.9f, halo = 1.6f, noise = 0.14f, grain = 1.4f, vignette = 0.15f, jpeg = 88),
            dateStamp = false, borders = every, fisheye = true),
        DigicamCamera("sr45", "SR45", Body.HANDYCAM, DigicamLook("sr45", "SR45", I, contrast = -0.1f, saturation = -0.18f, warmth = -0.35f, lift = 16,
            shadows = Tone(-4, 3, 9), soften = 0.45f, noise = 0.38f, chroma = 0.4f, grain = 1.8f, resolution = 720, jpeg = 55, stamp = Stamp.ORANGE, vignette = 0.2f),
            dateStamp = true, borders = every, defaultBorder = BorderStyle.HANDYCAM, light = LightKind.RAYS, video = true),
        DigicamCamera("nokia", "NOKIA", Body.CANDYBAR, DigicamLook("nokia", "NOKIA", H, contrast = 0.32f, saturation = 0.4f, warmth = 0.12f, black = 10, white = 225,
            levels = 22, noise = 0.22f, chroma = 0.2f, soften = 0.25f, resolution = 640, jpeg = 42, sharpen = 0.3f, grain = 2f),
            dateStamp = false, borders = every),
        DigicamCamera("s5", "5S", Body.SLAB, DigicamLook("s5", "5S", H, exposure = 0.12f, contrast = 0.3f, saturation = 0.48f, warmth = -0.04f, sky = 0.5f, foliage = 0.3f,
            sharpen = 1.3f, halo = 1.2f, noise = 0.05f, resolution = 2400, jpeg = 80),
            dateStamp = false, borders = every, light = LightKind.GLOW),
        DigicamCamera("s4", "4S", Body.SLAB, DigicamLook("s4", "4S", H, exposure = 0.2f, contrast = -0.12f, saturation = 0.06f, warmth = 0.22f, lift = 14, white = 240,
            soften = 0.32f, bloom = 0.35f, sharpen = 0.3f, noise = 0.1f, resolution = 1800, jpeg = 76, vignette = 0.1f),
            dateStamp = false, borders = every, light = LightKind.GLOW),
        DigicamCamera("motorola", "Motorola", Body.FLIP, DigicamLook("motorola", "Motorola", H, contrast = 0.12f, saturation = -0.28f, tint = 0.3f, warmth = -0.1f, lift = 10,
            soften = 0.42f, noise = 0.32f, chroma = 0.3f, resolution = 480, jpeg = 38, sharpen = 0.2f, shadows = Tone(6, -4, 8)),
            dateStamp = false, borders = every),
        DigicamCamera("fino35", "FiNO35", Body.FILM_COMPACT, DigicamLook("fino35", "FiNO35", E, exposure = 0.05f, contrast = 0.2f, saturation = 0.14f, warmth = 0.32f, tint = 0.05f,
            lift = 12, shadows = Tone(6, 0, -6), highlights = Tone(6, 2, -8), flash = 0.4f, vignette = 0.4f, noise = 0.4f, chroma = 0.08f, grain = 2.8f, bloom = 0.2f, jpeg = 86, stamp = Stamp.ORANGE),
            dateStamp = true, borders = every, light = LightKind.LEAK),
        DigicamCamera("dv", "DV", Body.DV, DigicamLook("dv", "DV", I, contrast = 0.05f, saturation = 0f, warmth = -0.1f, tint = -0.3f, lift = 18, soften = 0.5f, noise = 0.34f,
            chroma = 0.55f, grain = 2.2f, resolution = 640, jpeg = 48, vignette = 0.4f, aberration = 0.5f, stamp = Stamp.YELLOW),
            dateStamp = true, borders = every, defaultBorder = BorderStyle.DV, fisheye = true, video = true),
        DigicamCamera("canon", "Canon", Body.COMPACT, DigicamLook("canon", "Canon", D, exposure = 0.05f, contrast = 0.26f, saturation = 0.2f, warmth = 0.06f, white = 236,
            sharpen = 0.9f, noise = 0.1f, chroma = 0.06f, resolution = 1600, jpeg = 72, stamp = Stamp.ORANGE, bloom = 0.15f),
            dateStamp = true, borders = every),
        DigicamCamera("sx40", "SX40", Body.HANDYCAM, DigicamLook("sx40", "SX40", D, exposure = 0.5f, contrast = 0.08f, saturation = 0.32f, warmth = 0.1f, white = 226, sky = 0.65f,
            foliage = 0.2f, bloom = 0.65f, sharpen = 1.0f, noise = 0.12f, grain = 1.2f, resolution = 1280, jpeg = 70, stamp = Stamp.WHITE),
            dateStamp = true, borders = every, light = LightKind.RAYS, video = true),
        DigicamCamera("ccd", "CCD", Body.COMPACT, DigicamLook("ccd", "CCD", F, exposure = 0.1f, contrast = 0.38f, saturation = 0.18f, warmth = -0.08f, flash = 0.6f, white = 232,
            highlights = Tone(-2, 0, 6), sharpen = 1.1f, halo = 1.8f, noise = 0.2f, chroma = 0.15f, vignette = 0.3f, resolution = 1400, jpeg = 66, stamp = Stamp.ORANGE, bloom = 0.3f),
            dateStamp = true, borders = every, light = LightKind.GLOW),
        DigicamCamera("fsa", "FSA", Body.DISPOSABLE, DigicamLook("fsa", "FSA", F, exposure = -0.05f, contrast = 0.35f, saturation = 0.3f, warmth = 0.15f, tint = 0.1f, flash = 0.75f,
            vignette = 0.5f, grain = 3.2f, noise = 0.45f, chroma = 0.12f, lift = 8, black = 8, shadows = Tone(8, -3, -2), highlights = Tone(4, 4, -10), jpeg = 80, stamp = Stamp.ORANGE),
            dateStamp = true, borders = every, light = LightKind.LEAK),
        DigicamCamera("kodaka1", "Kodak A1", Body.FILM_COMPACT, DigicamLook("kodaka1", "Kodak A1", D, exposure = 0.12f, contrast = 0.12f, saturation = 0.1f, warmth = 0.7f, tint = -0.05f,
            white = 236, lift = 10, highlights = Tone(10, 4, -14), shadows = Tone(4, 0, -3), bloom = 0.45f, vignette = 0.3f, aberration = 0.3f, noise = 0.12f, grain = 2f, jpeg = 84, stamp = Stamp.ORANGE),
            dateStamp = true, borders = every, light = LightKind.LEAK),
        DigicamCamera("gr2", "GR2", Body.PREMIUM, DigicamLook("gr2", "GR2", D, exposure = -0.1f, contrast = 0.55f, saturation = -0.45f, warmth = -0.06f, black = 14, white = 244,
            sharpen = 1.5f, halo = 1.4f, noise = 0.2f, grain = 2.2f, vignette = 0.25f, shadows = Tone(-3, 0, 4), jpeg = 92),
            dateStamp = false, borders = every, light = LightKind.RAYS, fisheye = true),
        DigicamCamera("pola", "POLA", Body.INSTANT, DigicamLook("pola", "POLA", B, exposure = 0.22f, contrast = -0.08f, saturation = -0.08f, warmth = 0.08f, tint = 0.12f, lift = 26,
            white = 236, shadows = Tone(8, 2, 10), highlights = Tone(5, 3, -6), soften = 0.35f, bloom = 0.4f, vignette = 0.35f, noise = 0.15f, grain = 2f, jpeg = 90),
            dateStamp = false, borders = every, defaultBorder = BorderStyle.INSTANT, light = LightKind.GLOW),
        DigicamCamera("konica", "Konica", Body.COMPACT, DigicamLook("konica", "Konica", E, exposure = 0.15f, contrast = 0.2f, saturation = 0.3f, warmth = 0.25f, tint = -0.18f,
            foliage = 0.5f, sky = 0.3f, white = 234, bloom = 0.3f, sharpen = 0.7f, noise = 0.1f, resolution = 1800, jpeg = 74, grain = 1.5f, vignette = 0.2f, stamp = Stamp.YELLOW),
            dateStamp = true, borders = every),
        DigicamCamera("kodak200", "Kodak 200", Body.DISPOSABLE, DigicamLook("kodak200", "Kodak 200", E, contrast = 0.05f, saturation = -0.1f, warmth = 0.5f, tint = 0.06f, lift = 28,
            shadows = Tone(10, 2, -8), highlights = Tone(8, 2, -14), noise = 0.38f, chroma = 0.1f, grain = 3f, vignette = 0.45f, jpeg = 88, stamp = Stamp.ORANGE),
            dateStamp = true, borders = every, light = LightKind.LEAK),
        DigicamCamera("dcr", "DCR", Body.DV, DigicamLook("dcr", "DCR", I, contrast = -0.12f, saturation = 0.02f, warmth = -0.25f, tint = -0.45f, lift = 20, black = 10,
            shadows = Tone(-8, 4, 4), highlights = Tone(-4, 6, 8), soften = 0.42f, noise = 0.3f, chroma = 0.4f, grain = 2f, resolution = 800, jpeg = 52, stamp = Stamp.CYAN, vignette = 0.25f),
            dateStamp = true, borders = every, defaultBorder = BorderStyle.DV, light = LightKind.GLOW, video = true),
        DigicamCamera("mm8", "8mm", Body.SUPER8, DigicamLook("mm8", "8mm", E, exposure = -0.05f, contrast = 0.28f, saturation = -0.35f, warmth = 0.35f, lift = 18,
            shadows = Tone(10, 0, -10), highlights = Tone(6, 3, -12), grain = 3.6f, noise = 0.7f, shadowNoise = 0.8f, vignette = 0.7f, soften = 0.3f, aberration = 0.3f, jpeg = 90, bloom = 0.3f),
            dateStamp = false, borders = every, defaultBorder = BorderStyle.FILM, light = LightKind.LEAK, video = true),
        DigicamCamera("webcam", "Webcam", Body.WEBCAM, DigicamLook("webcam", "Webcam", I, exposure = 0.15f, contrast = -0.05f, saturation = -0.2f, warmth = -0.12f, tint = 0.05f,
            white = 228, soften = 0.5f, noise = 0.45f, chroma = 0.5f, resolution = 480, jpeg = 34, grain = 2.2f, sharpen = 0.1f),
            dateStamp = false, borders = every, video = true),
        DigicamCamera("slr90", "SLR 90", Body.SLR, DigicamLook("slr90", "SLR 90", E, exposure = -0.05f, contrast = 0.42f, saturation = 0.35f, warmth = 0.08f, tint = -0.1f,
            foliage = 0.4f, sky = 0.45f, black = 8, white = 246, shadows = Tone(-10, 2, 12), highlights = Tone(10, 6, -14), grain = 2.4f, noise = 0.22f, vignette = 0.35f, sharpen = 0.8f, jpeg = 92),
            dateStamp = false, borders = every, fisheye = true),
        DigicamCamera("slim", "Slim", Body.COMPACT, DigicamLook("slim", "Slim", D, exposure = 0.08f, contrast = 0.18f, saturation = 0f, warmth = -0.4f, white = 240,
            highlights = Tone(-4, 0, 8), sky = 0.5f, sharpen = 1.0f, noise = 0.1f, resolution = 1600, jpeg = 74, bloom = 0.2f, stamp = Stamp.WHITE),
            dateStamp = true, borders = every, light = LightKind.RAYS),
        DigicamCamera("flip2", "Flip 2", Body.FLIP, DigicamLook("flip2", "Flip 2", H, exposure = 0.25f, contrast = -0.02f, saturation = 0.1f, tint = 0.35f, white = 232,
            soften = 0.45f, bloom = 0.5f, noise = 0.35f, chroma = 0.25f, resolution = 600, jpeg = 40, lift = 12),
            dateStamp = false, borders = every, light = LightKind.GLOW),
        DigicamCamera("nightccd", "Night CCD", Body.COMPACT, DigicamLook("nightccd", "Night CCD", N, exposure = 0.3f, contrast = 0.4f, saturation = 0.3f, warmth = -0.2f, tint = 0.12f,
            black = 16, white = 236, shadows = Tone(-6, -4, 14), highlights = Tone(6, -2, 10), flash = 0.45f, bloom = 0.45f, noise = 0.5f, chroma = 0.4f, shadowNoise = 1f,
            grain = 1.6f, resolution = 1200, jpeg = 58, vignette = 0.4f, stamp = Stamp.ORANGE),
            dateStamp = true, borders = every, defaultBorder = BorderStyle.SECURITY, light = LightKind.GLOW),
        DigicamCamera("booth", "Booth", Body.INSTANT, DigicamLook("booth", "Booth", B, exposure = 0.1f, contrast = 0.4f, saturation = -1f, lift = 14, white = 236,
            highlights = Tone(1, 2, 4), noise = 0.3f, grain = 2.4f, vignette = 0.25f, soften = 0.15f, jpeg = 85),
            dateStamp = false, borders = every, defaultBorder = BorderStyle.PHOTO_WHITE, light = LightKind.RAYS),
        DigicamCamera("silver", "Silver", Body.SLAB, DigicamLook("silver", "Silver", D, contrast = 0.15f, saturation = -0.4f, warmth = -0.2f, highlights = Tone(-2, 1, 9),
            white = 244, lift = 6, sharpen = 1.2f, halo = 2f, noise = 0.1f, jpeg = 80),
            dateStamp = false, borders = every, light = LightKind.GLOW),
        DigicamCamera("teal", "Teal", Body.PREMIUM, DigicamLook("teal", "Teal", E, contrast = 0.3f, saturation = 0.05f, warmth = -0.05f, tint = -0.2f, shadows = Tone(-12, 6, 6),
            highlights = Tone(14, 4, -12), black = 8, sharpen = 0.8f, grain = 1.6f, noise = 0.15f, vignette = 0.3f, jpeg = 88),
            dateStamp = false, borders = every),
        DigicamCamera("sleepover", "Sleepover", Body.DISPOSABLE, DigicamLook("sleepover", "Sleepover", P, exposure = 0.2f, contrast = 0.28f, saturation = 0.3f, warmth = 0.1f, tint = 0.35f,
            flash = 0.55f, shadows = Tone(10, -6, 8), highlights = Tone(6, 0, -4), grain = 2.6f, noise = 0.4f, chroma = 0.2f, vignette = 0.5f, bloom = 0.4f, jpeg = 78, stamp = Stamp.PINK),
            dateStamp = true, borders = every, light = LightKind.LEAK),
        DigicamCamera("minipola", "Mini POLA", Body.INSTANT, DigicamLook("minipola", "Mini POLA", P, exposure = 0.3f, contrast = 0.05f, saturation = 0.1f, warmth = 0.2f, tint = 0.1f,
            lift = 18, white = 232, bloom = 0.6f, soften = 0.4f, highlights = Tone(8, 2, -6), shadows = Tone(6, -2, 8), noise = 0.15f, grain = 1.8f, vignette = 0.25f, jpeg = 90),
            dateStamp = false, borders = every, defaultBorder = BorderStyle.INSTANT, light = LightKind.GLOW),
        DigicamCamera("zoom60", "Zoom 60", Body.HANDYCAM, DigicamLook("zoom60", "Zoom 60", D, contrast = 0.35f, saturation = 0.25f, warmth = -0.3f, white = 240, sky = 0.9f,
            sharpen = 1.2f, vignette = 0.3f, resolution = 1440, jpeg = 80, noise = 0.08f, stamp = Stamp.WHITE),
            dateStamp = true, borders = every, defaultBorder = BorderStyle.HANDYCAM, fisheye = true, video = true),
        DigicamCamera("hk90s", "HK90S", Body.HANDYCAM, DigicamLook("hk90s", "HK90S", E, contrast = 0.15f, saturation = 0.35f, warmth = 0.35f, resolution = 960, soften = 0.3f,
            highlights = Tone(8, 4, -10), bloom = 0.5f, jpeg = 62, vignette = 0.3f, noise = 0.2f, stamp = Stamp.ORANGE),
            dateStamp = true, borders = every, defaultBorder = BorderStyle.VHS, video = true),
        DigicamCamera("q10", "Q10", Body.QWERTY, DigicamLook("q10", "Q10", H, contrast = 0.14f, saturation = -0.5f, tint = -0.05f, black = 10, white = 232, sharpen = 0.6f,
            noise = 0.3f, chroma = 0.08f, resolution = 1024, jpeg = 60, grain = 1.6f, vignette = 0.15f, stamp = Stamp.WHITE),
            dateStamp = true, borders = every),
        DigicamCamera("hdc", "HDC", Body.HANDYCAM, DigicamLook("hdc", "HDC", D, contrast = 0.3f, saturation = 0.15f, warmth = -0.05f, resolution = 1280, sharpen = 1.3f,
            noise = 0.15f, stamp = Stamp.WHITE, halo = 1.2f),
            dateStamp = true, borders = every, defaultBorder = BorderStyle.HANDYCAM, fisheye = true, video = true),
        DigicamCamera("preel", "P-Reel", Body.VIEWER, DigicamLook("preel", "P-Reel", E, exposure = -0.08f, contrast = 0.18f, saturation = -0.15f, warmth = 0.55f, tint = 0.1f,
            lift = 20, shadows = Tone(12, 2, -12), highlights = Tone(10, 4, -18), grain = 2.8f, noise = 0.5f, vignette = 0.6f, soften = 0.22f, bloom = 0.3f, jpeg = 90),
            dateStamp = false, borders = every, defaultBorder = BorderStyle.FILM, light = LightKind.LEAK),
        DigicamCamera("blast", "BLAST", Body.COMPACT, DigicamLook("blast", "BLAST", F, exposure = 0.18f, contrast = 0.42f, saturation = -0.06f, warmth = -0.04f, tint = -0.05f,
            black = 4, white = 250, flash = 0.8f, shadows = Tone(-4, 0, 6), highlights = Tone(6, 4, -4), sharpen = 0.8f, noise = 0.16f, grain = 1.6f, vignette = 0.25f, jpeg = 84),
            dateStamp = false, borders = every, light = LightKind.STREAK),
        DigicamCamera("halo", "HALO", Body.PREMIUM, DigicamLook("halo", "HALO", I, exposure = -0.1f, contrast = 0.3f, saturation = -0.08f, warmth = 0.08f, tint = -0.04f,
            lift = 4, shadows = Tone(-6, 1, 6), highlights = Tone(8, 4, -6), bloom = 0.25f, sharpen = 0.5f, noise = 0.12f, grain = 1.8f, vignette = 0.32f, jpeg = 86),
            dateStamp = false, borders = every),
    )

    /** The kind of sensor chain each camera has; the look decides colour, this decides how the picture is made. */
    private fun sensorOf(c: DigicamCamera): Sensor = when (c.id) {
        "s5", "s4" -> Sensor.MODERN
        "silver", "fujix" -> Sensor.COMPACT.copy(smear = 0.3f, blocks = 0.3f)
        else -> when (c.body) {
            Body.COMPACT -> Sensor.COMPACT
            Body.PREMIUM -> Sensor.PREMIUM
            Body.SLAB -> Sensor.COMPACT
            Body.RANGEFINDER -> Sensor.PREMIUM
            Body.CANDYBAR, Body.FLIP, Body.QWERTY -> Sensor.PHONE
            Body.WEBCAM -> Sensor.WEBCAM
            Body.HANDYCAM, Body.DV -> Sensor.CAMCORDER
            else -> Sensor.FILM
        }
    }

    val all: List<DigicamCamera> = made.map { it.copy(look = sensorOf(it).apply(it.look)) }

    /** The cameras offered first, as free filters. */
    val free = listOf("hk90s", "q10", "hdc", "preel", "mm8", "blast", "halo")

    fun of(id: String?): DigicamCamera = all.firstOrNull { it.id == id } ?: all[0]
}
