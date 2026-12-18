package com.mediastudio.image.draw

/**
 * The shelf's own, simpler grouping. Every sticker belongs to exactly one group here, however many
 * [StickerCategory] values it carries for searching. "All" is not a group: it is every sticker.
 */
enum class StickerGroup(val label: String) {
    CATS("Cats"), DOGS("Dogs"), ANIMALS("Animals"), FACES("Faces"), GESTURES("Hands & signs"),
    REACTIONS("Reactions & memes"), LOVE("Hearts & love"), STARS("Stars & sparkles"), NATURE("Nature & weather"),
    FOOD("Food & drink"), OBJECTS("Objects"), TECH("Tech & retro"), WORDS("Words"),
    DOODLES("Arrows & doodles"), PAPER("Frames & paper"), DECOR("Decor & Y2K"),
}

object StickerGroups {
    private val byId: Map<String, StickerGroup> = buildMap {
        fun to(group: StickerGroup, vararg ids: String) = ids.forEach { put(it, group) }
        to(StickerGroup.STARS, "sparkle", "sparkle_trio", "chrome_star", "puffy_star", "star_cluster", "starburst")
        to(StickerGroup.ANIMALS, "butterfly", "bunny", "kitty", "cu_frog")
        to(StickerGroup.FACES, "smiley", "wink", "cu_ghost")
        to(StickerGroup.FOOD, "cherries", "cu_boba", "cu_toast", "cu_milk", "cu_berry", "cu_avocado", "cu_onigiri", "cu_egg")
        to(StickerGroup.NATURE, "rainbow", "cloud", "sun", "moon", "planet", "mushroom", "leaf", "bubbles", "daisy", "flower_power", "cu_cactus", "cu_sleep_moon")
        to(StickerGroup.LOVE, "cu_heart_pal", "love_letter", "winged_heart", "heart_lock", "heart_arrow")
        to(StickerGroup.DOODLES, "arrow", "squiggle", "cursor")
        to(StickerGroup.PAPER, "checker", "tape", "tape_grid", "frame", "hello")
        to(StickerGroup.OBJECTS, "globe", "camera", "headphones", "crown", "diamond", "target")
        to(StickerGroup.TECH, "cd", "disco", "flip_phone")
    }

    fun of(sticker: Sticker): StickerGroup {
        byId[sticker.id]?.let { return it }
        val id = sticker.id
        val c = sticker.categories
        return when {
            id.startsWith("cat_") -> StickerGroup.CATS
            id.startsWith("dog_") -> StickerGroup.DOGS
            id.startsWith("in_") || id.startsWith("so_") -> StickerGroup.REACTIONS
            id.startsWith("fu_") -> StickerGroup.FACES
            id.startsWith("he_") -> StickerGroup.LOVE
            id.startsWith("st_") -> StickerGroup.STARS
            id.startsWith("bf_") -> StickerGroup.ANIMALS
            id.startsWith("ch_") -> StickerGroup.DECOR
            id.startsWith("re_") -> StickerGroup.TECH
            id.startsWith("ar_") || id.startsWith("do_") -> StickerGroup.DOODLES
            id.startsWith("fr_") || id.startsWith("co_") || id.startsWith("sb_") -> StickerGroup.PAPER
            id.startsWith("ty_") -> StickerGroup.WORDS
            StickerCategory.CAT_MEMES in c -> StickerGroup.CATS
            StickerCategory.DOG_MEMES in c -> StickerGroup.DOGS
            StickerCategory.EMOJI in c -> StickerGroup.FACES
            StickerCategory.ANIMALS in c || StickerCategory.BUTTERFLIES in c -> StickerGroup.ANIMALS
            StickerCategory.HEARTS in c -> StickerGroup.LOVE
            StickerCategory.STARS in c -> StickerGroup.STARS
            StickerCategory.FOOD in c -> StickerGroup.FOOD
            StickerCategory.SEASONAL in c -> StickerGroup.NATURE
            StickerCategory.INTERNET in c -> StickerGroup.REACTIONS
            StickerCategory.SOCIAL in c -> if (sticker.source == StickerSource.TWEMOJI) StickerGroup.GESTURES else StickerGroup.REACTIONS
            StickerCategory.SCRAPBOOK in c || StickerCategory.COLLAGE in c || StickerCategory.FRAMES in c -> StickerGroup.PAPER
            StickerCategory.RETRO in c -> StickerGroup.TECH
            StickerCategory.OBJECTS in c -> StickerGroup.OBJECTS
            StickerCategory.TYPOGRAPHY in c -> StickerGroup.WORDS
            StickerCategory.ARROWS in c || StickerCategory.DOODLES in c -> StickerGroup.DOODLES
            else -> StickerGroup.DECOR
        }
    }
}
