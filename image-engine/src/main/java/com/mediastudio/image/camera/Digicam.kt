package com.mediastudio.image.camera

import kotlin.math.max
import kotlin.math.min

enum class Stamp { NONE, ORANGE, YELLOW, RED, WHITE, GREEN, CYAN, PINK }

/** The order of the date a camera prints. */
enum class StampFormat(val label: String) {
    YEAR_FIRST("'26 12 03"), DAY_FIRST("03 12 '26"), MONTH_FIRST("12 03 '26"),
    /** Plain pixel text, like a camcorder overlay. */
    ISO("2026-12-03"), DOTTED("03.12.2026"), SLASH("12/03/2026"),
    /** With the time of day. */
    TIME("14:07"), YEAR_TIME("'26 12 03 14:07"), ISO_TIME("2026-12-03 14:07"),
}

enum class LookGroup(val label: String) {
    DAY("Daylight"), INDOOR("Indoor"), FLASH("Flash"), NIGHT("Night"), PARTY("Party"),
    BOOTH("Photo booth"), PHONE("Early phone"), ERA("Era"),
}

/** Three channel offsets, in 8 bit levels. */
data class Tone(val r: Int, val g: Int, val b: Int) {
    companion object {
        val NONE = Tone(0, 0, 0)
    }
}

/**
 * The recipe of one look. Distances are relative to a picture 1600 pixels long, so a small
 * preview and a full size photo match.
 */
data class DigicamLook(
    val id: String,
    val name: String,
    val group: LookGroup,
    /** In stops. */
    val exposure: Float = 0f,
    val contrast: Float = 0f,
    val saturation: Float = 0f,
    /** Positive is warmer. */
    val warmth: Float = 0f,
    /** Positive is magenta, negative green. */
    val tint: Float = 0f,
    /** Input levels that become black and white; a low white clips highlights. */
    val black: Int = 0,
    val white: Int = 255,
    /** Raises the darkest output level, for faded prints. */
    val lift: Int = 0,
    val shadows: Tone = Tone.NONE,
    val highlights: Tone = Tone.NONE,
    /** Deepens blue skies. */
    val sky: Float = 0f,
    /** Moves greens towards yellow when positive, towards cyan when negative. */
    val foliage: Float = 0f,
    val redPop: Float = 0f,
    val soften: Float = 0f,
    val sharpen: Float = 0f,
    /** Width of the sharpening halo. */
    val halo: Float = 1.5f,
    val bloom: Float = 0f,
    /** Colour fringes towards the corners. */
    val aberration: Float = 0f,
    val vignette: Float = 0f,
    /** Bright centre with fall-off, as from a small built-in flash. */
    val flash: Float = 0f,
    val noise: Float = 0f,
    val chroma: Float = 0f,
    /** How much more noise the shadows carry than the highlights. */
    val shadowNoise: Float = 0.6f,
    val grain: Float = 1.5f,
    /** Longest side the sensor resolves, or 0 for the full picture. */
    val resolution: Int = 0,
    val blocky: Boolean = false,
    /** Levels per channel, or 0 for all of them. */
    val levels: Int = 0,
    /** Quality of the simulated in-camera JPEG, applied when a photo is made; 100 is none. */
    val jpeg: Int = 100,
    val stamp: Stamp = Stamp.NONE,
    /** A small sensor's habits (see [Sensor]); all off unless a camera sets them. */
    val smear: Float = 0f,
    val fringe: Float = 0f,
    val bleed: Float = 0f,
    val smudge: Float = 0f,
    val blocks: Float = 0f,
    /**
     * Film and sensor texture on top of the grain: clumpy midtone grain, colour speckle and a few specks of
     * dust. Every look has some, because a clean digital picture never looks like a camera.
     */
    val texture: Float = 0.7f,
) {
    /**
     * The same look with its grain held down: every camera keeps its character, but none is allowed to
     * bury the picture in noise. Both the live GPU path and the saved CPU path use this one cap.
     */
    fun tamed(): DigicamLook = copy(
        noise = min(noise, 0.5f) * 0.5f,
        chroma = min(chroma, 0.45f) * 0.55f,
        texture = min(texture, 0.6f) * 0.4f,
        shadowNoise = min(shadowNoise, 0.6f),
    )
}

/**
 * What a small early-2000s sensor and its processor do to a picture, apart from colour. A real compact digicam:
 * clips highlights early and hard; sharpens edges in-camera until they carry halos; spills bright spots down the
 * sensor column (smear); lets colours part at high contrast edges (purple fringes); stores colour at lower detail
 * than brightness, so it bleeds; wipes dark flat areas into smears with noise reduction (and leaves colour
 * blotches instead of film grain); and saves in blocks (JPEG). Camcorders do the same with stronger colour bleed
 * and tape-like compression. Phones of the time did all of it, coarser and at tiny sizes. Film cameras only
 * keep a little lens fringing; their character is grain and colour, which the looks already hold.
 */
data class Sensor(
    val smear: Float = 0f,
    val fringe: Float = 0f,
    val bleed: Float = 0f,
    val smudge: Float = 0f,
    val blocks: Float = 0f,
    /** Least in-camera sharpening, and the white level it clips at. */
    val sharpen: Float = 0f,
    val white: Int = 255,
    /** Added punch of the JPEG engine, and the least colour blotching. */
    val contrast: Float = 0f,
    val chroma: Float = 0f,
    /** Least strength of the built-in flash, for cameras that fire it. */
    val flash: Float = 0f,
    /** Longest side the sensor resolves (0 for no limit) and the colour boost of its JPEG engine. */
    val resolution: Int = 0,
    val saturation: Float = 0f,
    /** Least sensor noise: small sensors are never clean. */
    val noise: Float = 0f,
) {
    fun apply(look: DigicamLook): DigicamLook = look.copy(
        smear = max(look.smear, smear), fringe = max(look.fringe, fringe), bleed = max(look.bleed, bleed),
        smudge = max(look.smudge, smudge), blocks = max(look.blocks, blocks),
        sharpen = max(look.sharpen, sharpen), white = min(look.white, white),
        contrast = look.contrast + contrast, chroma = max(look.chroma, chroma),
        flash = if (look.flash > 0f) max(look.flash, flash) else look.flash,
        resolution = if (resolution <= 0) look.resolution else if (look.resolution in 1 until resolution) look.resolution else resolution,
        saturation = look.saturation + saturation,
        noise = max(look.noise, noise),
    )

    companion object {
        val COMPACT = Sensor(smear = 0.55f, fringe = 0.7f, bleed = 0.45f, smudge = 0.4f, blocks = 0.45f, sharpen = 0.9f, white = 238, contrast = 0.08f, chroma = 0.12f, flash = 0.7f, resolution = 1800, saturation = 0.08f, noise = 0.1f)
        val PREMIUM = Sensor(smear = 0.25f, fringe = 0.35f, bleed = 0.15f, smudge = 0.2f, blocks = 0.2f, sharpen = 0.6f, white = 246, contrast = 0.04f, chroma = 0.06f, resolution = 2400, noise = 0.05f)
        val MODERN = Sensor(smear = 0f, fringe = 0.2f, bleed = 0.15f, smudge = 0.45f, blocks = 0.25f, sharpen = 1.0f, white = 248, contrast = 0.04f, noise = 0.04f)
        val PHONE = Sensor(smear = 0.2f, fringe = 0.3f, bleed = 0.85f, smudge = 0.6f, blocks = 0.8f, sharpen = 0.5f, white = 232, contrast = 0.05f, chroma = 0.2f, resolution = 960, noise = 0.18f)
        val CAMCORDER = Sensor(smear = 0.75f, fringe = 0.5f, bleed = 1f, smudge = 0.35f, blocks = 0.4f, sharpen = 0.7f, white = 240, chroma = 0.14f, resolution = 1000, noise = 0.2f)
        val WEBCAM = Sensor(smear = 0.1f, fringe = 0.2f, bleed = 1f, smudge = 0.8f, blocks = 1f, sharpen = 0.3f, white = 230, chroma = 0.3f, resolution = 480, noise = 0.3f)
        val FILM = Sensor(fringe = 0.25f)
    }
}

object Digicam {
    val presets: List<DigicamLook> = listOf(
        // Daylight
        DigicamLook("pocket2002", "Pocket 2002", LookGroup.DAY, contrast = 0.18f, saturation = 0.12f, white = 238,
            sharpen = 0.8f, noise = 0.12f, chroma = 0.1f, resolution = 1600, jpeg = 72, stamp = Stamp.ORANGE),
        DigicamLook("sunny_pocket", "Sunny Pocket", LookGroup.DAY, exposure = 0.18f, contrast = 0.22f, saturation = 0.22f,
            warmth = 0.18f, white = 232, sky = 0.35f, sharpen = 0.9f, bloom = 0.25f, noise = 0.05f, jpeg = 82),
        DigicamLook("silver", "Silver Snapshot", LookGroup.DAY, contrast = 0.12f, saturation = -0.22f, warmth = -0.12f,
            white = 244, highlights = Tone(-2, 1, 7), sharpen = 1.0f, halo = 2f, noise = 0.1f, jpeg = 80),
        DigicamLook("blue_sky", "Blue Sky Five", LookGroup.DAY, contrast = 0.2f, saturation = 0.1f, warmth = -0.18f,
            white = 240, sky = 0.8f, sharpen = 0.7f, vignette = 0.2f, resolution = 2200, jpeg = 85),
        DigicamLook("meadow", "Meadow Auto", LookGroup.DAY, contrast = 0.1f, saturation = 0.24f, tint = -0.22f,
            foliage = 0.7f, white = 240, sharpen = 0.8f, noise = 0.08f, jpeg = 80),
        DigicamLook("beach", "Beach Holiday", LookGroup.DAY, exposure = 0.34f, contrast = 0.16f, saturation = 0.18f,
            warmth = 0.1f, white = 224, sky = 0.5f, foliage = -0.5f, bloom = 0.4f, sharpen = 0.5f, jpeg = 84,
            stamp = Stamp.YELLOW),
        DigicamLook("overcast", "Overcast CCD", LookGroup.DAY, contrast = -0.06f, saturation = -0.1f, warmth = -0.3f,
            tint = -0.08f, lift = 10, shadows = Tone(-3, 2, 6), soften = 0.2f, sharpen = 0.4f, noise = 0.14f,
            chroma = 0.12f, jpeg = 78),
        DigicamLook("golden_compact", "Golden Compact", LookGroup.DAY, exposure = 0.1f, contrast = 0.15f,
            saturation = 0.14f, warmth = 0.62f, white = 236, highlights = Tone(8, 3, -12), bloom = 0.35f,
            vignette = 0.25f, aberration = 0.2f, noise = 0.08f, jpeg = 82),
        DigicamLook("city_walk", "City Walk", LookGroup.DAY, contrast = 0.3f, saturation = -0.06f, black = 8, white = 242,
            shadows = Tone(-4, 3, 8), highlights = Tone(5, 1, -4), sharpen = 1.1f, noise = 0.1f, jpeg = 76,
            stamp = Stamp.WHITE),
        DigicamLook("vivid_mode", "Vivid Mode", LookGroup.DAY, contrast = 0.34f, saturation = 0.48f, white = 234,
            redPop = 0.4f, sky = 0.3f, sharpen = 1.3f, halo = 2.4f, jpeg = 70),
        // Indoor
        DigicamLook("tungsten", "Kitchen Tungsten", LookGroup.INDOOR, exposure = 0.08f, warmth = 0.78f, tint = -0.06f,
            saturation = 0.04f, contrast = 0.08f, soften = 0.25f, noise = 0.3f, chroma = 0.3f, resolution = 1600,
            jpeg = 68, stamp = Stamp.ORANGE),
        DigicamLook("fluorescent", "Fluorescent Office", LookGroup.INDOOR, tint = -0.55f, warmth = -0.1f,
            saturation = -0.12f, lift = 8, shadows = Tone(-4, 9, 1), noise = 0.2f, chroma = 0.18f, sharpen = 0.6f, jpeg = 72),
        DigicamLook("bedroom", "Bedroom Lamp", LookGroup.INDOOR, exposure = -0.08f, warmth = 0.45f, tint = 0.18f,
            lift = 14, contrast = -0.08f, shadows = Tone(10, -2, 4), soften = 0.4f, noise = 0.32f, chroma = 0.26f,
            vignette = 0.3f, jpeg = 70),
        DigicamLook("mall", "Mall Afternoon", LookGroup.INDOOR, exposure = 0.24f, warmth = 0.08f, tint = 0.1f,
            contrast = 0.05f, saturation = 0.08f, white = 232, soften = 0.15f, bloom = 0.3f, noise = 0.12f, jpeg = 76),
        DigicamLook("soft_digital", "Soft Digital", LookGroup.INDOOR, exposure = 0.12f, contrast = -0.14f,
            saturation = -0.06f, lift = 18, soften = 0.7f, bloom = 0.5f, highlights = Tone(6, 0, 4), noise = 0.05f,
            jpeg = 86),
        DigicamLook("museum", "Museum Quiet", LookGroup.INDOOR, exposure = -0.2f, saturation = -0.3f, warmth = 0.2f,
            contrast = 0.1f, black = 6, vignette = 0.45f, noise = 0.22f, chroma = 0.08f, grain = 1.2f, jpeg = 80),
        DigicamLook("cafe", "Café Warm", LookGroup.INDOOR, warmth = 0.34f, contrast = 0.2f, saturation = 0.1f, black = 6,
            shadows = Tone(8, -1, -8), highlights = Tone(4, 3, -6), redPop = 0.3f, vignette = 0.3f, noise = 0.16f,
            sharpen = 0.5f, jpeg = 78),
        // Flash
        DigicamLook("ccd_flash", "CCD Flash", LookGroup.FLASH, flash = 0.75f, contrast = 0.26f, saturation = 0.1f,
            warmth = -0.14f, white = 228, sharpen = 1.0f, noise = 0.12f, chroma = 0.1f, jpeg = 74, stamp = Stamp.ORANGE),
        DigicamLook("flash_memory", "Flash Memory", LookGroup.FLASH, flash = 0.55f, exposure = 0.1f, warmth = 0.2f,
            tint = 0.12f, lift = 12, soften = 0.3f, bloom = 0.45f, noise = 0.16f, chroma = 0.14f, vignette = 0.2f, jpeg = 70),
        DigicamLook("mirror", "Mirror Selfie", LookGroup.FLASH, flash = 0.9f, exposure = -0.12f, contrast = 0.2f,
            warmth = -0.28f, saturation = -0.12f, vignette = 0.4f, bloom = 0.5f, sharpen = 0.5f, noise = 0.2f, jpeg = 72),
        DigicamLook("hard_flash", "Hard Flash", LookGroup.FLASH, flash = 1.0f, contrast = 0.45f, black = 16, white = 220,
            saturation = 0.16f, sharpen = 1.4f, halo = 1.8f, noise = 0.08f, jpeg = 76),
        DigicamLook("slow_sync", "Slow Sync", LookGroup.FLASH, flash = 0.45f, warmth = 0.4f, contrast = 0.1f,
            shadows = Tone(14, 2, -6), soften = 0.5f, aberration = 0.55f, bloom = 0.35f, noise = 0.18f, chroma = 0.2f,
            jpeg = 74, stamp = Stamp.RED),
        DigicamLook("red_carpet", "Red Carpet", LookGroup.FLASH, flash = 0.65f, exposure = 0.16f, saturation = 0.2f,
            redPop = 0.8f, tint = 0.16f, white = 226, sharpen = 0.9f, bloom = 0.2f, jpeg = 84),
        DigicamLook("locker", "Locker Room", LookGroup.FLASH, flash = 0.7f, tint = -0.34f, warmth = -0.2f,
            contrast = 0.22f, black = 10, saturation = -0.2f, sharpen = 0.9f, noise = 0.24f, chroma = 0.2f,
            resolution = 1280, jpeg = 60),
        // Night
        DigicamLook("night_ccd", "Night CCD", LookGroup.NIGHT, exposure = -0.24f, contrast = 0.2f, warmth = -0.3f,
            shadows = Tone(-4, 0, 14), noise = 0.55f, chroma = 0.45f, shadowNoise = 1f, soften = 0.2f, bloom = 0.4f,
            vignette = 0.25f, resolution = 1600, jpeg = 66, stamp = Stamp.ORANGE),
        DigicamLook("blue_hour", "Blue Hour CCD", LookGroup.NIGHT, exposure = -0.1f, warmth = -0.7f, tint = 0.1f,
            saturation = 0.08f, lift = 8, shadows = Tone(-8, -1, 20), highlights = Tone(-4, 2, 8), noise = 0.26f,
            chroma = 0.2f, bloom = 0.25f, jpeg = 78),
        DigicamLook("neon", "Neon Street", LookGroup.NIGHT, contrast = 0.36f, saturation = 0.42f, tint = 0.28f, black = 12,
            white = 232, shadows = Tone(6, -6, 18), bloom = 0.75f, aberration = 0.6f, noise = 0.3f, chroma = 0.3f, jpeg = 74),
        DigicamLook("high_iso", "High ISO", LookGroup.NIGHT, exposure = 0.3f, contrast = -0.05f, saturation = -0.16f,
            lift = 22, noise = 0.9f, chroma = 0.7f, shadowNoise = 0.8f, grain = 2.2f, soften = 0.35f, sharpen = 0.6f,
            resolution = 1280, jpeg = 58),
        DigicamLook("concert", "Concert Crowd", LookGroup.NIGHT, contrast = 0.3f, saturation = 0.3f, warmth = 0.15f,
            tint = 0.4f, black = 18, white = 224, bloom = 0.9f, noise = 0.45f, chroma = 0.35f, soften = 0.45f,
            resolution = 1280, jpeg = 55),
        DigicamLook("midnight_drive", "Midnight Drive", LookGroup.NIGHT, exposure = -0.3f, contrast = 0.28f,
            saturation = -0.1f, shadows = Tone(-10, 8, 14), highlights = Tone(14, 2, -14), bloom = 0.55f,
            vignette = 0.45f, aberration = 0.35f, noise = 0.3f, chroma = 0.12f, jpeg = 76),
        DigicamLook("candle", "Candle Auto", LookGroup.NIGHT, exposure = 0.05f, warmth = 0.95f, saturation = 0.1f,
            black = 8, vignette = 0.55f, bloom = 0.65f, noise = 0.4f, chroma = 0.25f, soften = 0.4f, jpeg = 68),
        // Party
        DigicamLook("party_flash", "Party Flash", LookGroup.PARTY, flash = 0.85f, contrast = 0.3f, saturation = 0.3f,
            tint = 0.14f, white = 226, shadows = Tone(2, -4, 10), sharpen = 0.9f, noise = 0.2f, chroma = 0.22f,
            aberration = 0.25f, jpeg = 66, stamp = Stamp.ORANGE),
        DigicamLook("crush", "Digital Crush", LookGroup.PARTY, contrast = 0.4f, saturation = 0.35f, black = 22, white = 218,
            sharpen = 1.5f, halo = 2.8f, noise = 0.18f, levels = 40, resolution = 960, jpeg = 38),
        DigicamLook("birthday", "Birthday Cake", LookGroup.PARTY, flash = 0.35f, warmth = 0.38f, saturation = 0.24f,
            exposure = 0.2f, highlights = Tone(8, 2, -4), bloom = 0.45f, soften = 0.2f, redPop = 0.3f, noise = 0.14f,
            jpeg = 76, stamp = Stamp.YELLOW),
        DigicamLook("club", "Club Magenta", LookGroup.PARTY, flash = 0.5f, tint = 0.72f, warmth = -0.2f, contrast = 0.24f,
            saturation = 0.2f, shadows = Tone(12, -10, 18), bloom = 0.5f, aberration = 0.7f, noise = 0.3f, chroma = 0.3f,
            jpeg = 64),
        DigicamLook("prom", "Prom Night", LookGroup.PARTY, flash = 0.55f, exposure = 0.14f, contrast = -0.04f, lift = 16,
            saturation = -0.08f, highlights = Tone(10, 2, 8), shadows = Tone(0, -2, 12), soften = 0.55f, bloom = 0.7f,
            noise = 0.08f, jpeg = 84),
        DigicamLook("sleepover", "Sleepover", LookGroup.PARTY, flash = 0.6f, warmth = 0.12f, tint = -0.2f, lift = 20,
            contrast = -0.1f, saturation = -0.14f, noise = 0.36f, chroma = 0.3f, resolution = 1024, jpeg = 55,
            stamp = Stamp.RED),
        // Photo booth
        DigicamLook("booth_mono", "Booth Mono", LookGroup.BOOTH, saturation = -1f, contrast = 0.36f, black = 14,
            white = 228, flash = 0.4f, noise = 0.2f, grain = 1.8f, vignette = 0.3f, sharpen = 0.5f, jpeg = 80),
        DigicamLook("booth_colour", "Booth Colour", LookGroup.BOOTH, exposure = 0.2f, contrast = 0.14f, saturation = 0.14f,
            flash = 0.3f, white = 230, highlights = Tone(4, 0, 6), soften = 0.3f, vignette = 0.15f, bloom = 0.25f, jpeg = 80),
        DigicamLook("sepia_kiosk", "Sepia Kiosk", LookGroup.BOOTH, saturation = -1f, contrast = 0.14f, lift = 14,
            shadows = Tone(22, 6, -14), highlights = Tone(8, 0, -22), vignette = 0.5f, soften = 0.3f, noise = 0.16f, jpeg = 78),
        DigicamLook("sticker_booth", "Sticker Booth", LookGroup.BOOTH, exposure = 0.45f, contrast = -0.08f,
            saturation = 0.06f, tint = 0.24f, lift = 24, white = 232, soften = 0.8f, bloom = 0.8f, jpeg = 88),
        // Early phone
        DigicamLook("early_phone", "Early Phone", LookGroup.PHONE, contrast = 0.1f, saturation = -0.2f, tint = -0.12f,
            white = 236, sharpen = 1.2f, noise = 0.28f, chroma = 0.3f, resolution = 640, jpeg = 45),
        DigicamLook("flip_vga", "Flip Phone VGA", LookGroup.PHONE, contrast = 0.2f, saturation = 0.08f, warmth = -0.25f,
            white = 226, levels = 32, resolution = 400, blocky = true, noise = 0.22f, chroma = 0.2f, grain = 1f, jpeg = 40),
        DigicamLook("phone_night", "Phone Night", LookGroup.PHONE, exposure = 0.2f, saturation = -0.4f, tint = -0.3f,
            lift = 18, noise = 0.75f, chroma = 0.75f, grain = 2.6f, soften = 0.6f, resolution = 480, jpeg = 36,
            vignette = 0.35f),
        DigicamLook("chat_cam", "Chat Cam", LookGroup.PHONE, exposure = 0.3f, contrast = -0.1f, saturation = -0.1f,
            warmth = 0.2f, lift = 16, white = 224, soften = 0.7f, resolution = 360, noise = 0.3f, chroma = 0.35f,
            levels = 48, jpeg = 42),
        // Era
        DigicamLook("summer2005", "Summer 2005", LookGroup.ERA, exposure = 0.2f, contrast = 0.12f, saturation = 0.26f,
            warmth = 0.28f, tint = 0.06f, white = 232, shadows = Tone(-6, 6, 12), highlights = Tone(10, 4, -10),
            sky = 0.35f, bloom = 0.2f, noise = 0.1f, jpeg = 74, stamp = Stamp.ORANGE),
        DigicamLook("chrome", "Chrome Pocket", LookGroup.ERA, contrast = 0.42f, saturation = -0.34f, warmth = -0.2f,
            black = 10, white = 236, highlights = Tone(-4, 2, 10), sharpen = 1.2f, halo = 2f, vignette = 0.2f, jpeg = 82),
        DigicamLook("cool_compact", "Cool Compact", LookGroup.ERA, warmth = -0.5f, tint = -0.14f, contrast = 0.14f,
            saturation = 0.1f, white = 238, sharpen = 0.8f, noise = 0.12f, chroma = 0.1f, jpeg = 76),
        DigicamLook("warm_snapshot", "Warm Snapshot", LookGroup.ERA, warmth = 0.5f, tint = 0.1f, contrast = 0.08f,
            lift = 12, saturation = 0.06f, white = 238, soften = 0.15f, noise = 0.12f, vignette = 0.2f, jpeg = 76,
            stamp = Stamp.ORANGE),
        DigicamLook("cross", "Cross Mode", LookGroup.ERA, contrast = 0.32f, saturation = 0.24f,
            shadows = Tone(-18, 4, 26), highlights = Tone(16, 12, -30), foliage = 0.5f, sharpen = 0.7f, vignette = 0.25f,
            jpeg = 78),
        DigicamLook("archive", "Faded Archive", LookGroup.ERA, saturation = -0.4f, contrast = -0.2f, lift = 36,
            warmth = 0.2f, tint = 0.08f, highlights = Tone(-6, -8, -20), soften = 0.35f, noise = 0.2f, grain = 2f,
            vignette = 0.35f, jpeg = 70),
        DigicamLook("teal_memory", "Teal Memory", LookGroup.ERA, contrast = 0.1f, saturation = -0.08f, lift = 14,
            shadows = Tone(-16, 10, 14), highlights = Tone(12, 0, -6), foliage = -0.6f, noise = 0.14f, soften = 0.2f, jpeg = 76),
        DigicamLook("webcam", "Lo-Res Webcam", LookGroup.ERA, exposure = 0.1f, saturation = -0.28f, warmth = -0.35f,
            lift = 20, contrast = -0.12f, resolution = 320, blocky = true, noise = 0.35f, chroma = 0.25f, levels = 28,
            grain = 1f, jpeg = 50),
    )

    fun of(id: String): DigicamLook = presets.firstOrNull { it.id == id } ?: presets[0]
}
