# 4.4.7 – Stickers: finish, proper groups, sticker maker, moodboard

- **Finish.** Every sticker (the 313 drawn ones and the 289-emoji pack) is now drawn through `ShadingPainter`: large flat colour areas become soft light-to-shade gradients and big shapes get a gloss highlight. White borders, outlines and near-black ink are left alone. This is a restyle of the existing art, not a redraw: shapes and colours are the ones you already had, so they still look the same.
- **Groups.** New `StickerGroup` (16 shelves: Cats, Dogs, Animals, Faces, Hands & signs, Reactions & memes, Hearts & love, Stars & sparkles, Nature & weather, Food & drink, Objects, Tech & retro, Words, Arrows & doodles, Frames & paper, Decor & Y2K). Every sticker is in exactly one (test: `StickerGroupTest`). Shelf tabs: **All**, Recent, Favourites, My stickers, then the groups. Search covers everything including your own.
- **Sticker maker.** "Create" in the sticker panel: pick a photo, switch "Remove background" on or off, see the result, name it and save. Output is a 512 px PNG with a white die-cut border and soft shadow, kept in the app's files (`CustomStickers`) and listed under My stickers and All; hold one to delete it.
- **Moodboard.** The moodboard's sticker panel now uses the same shelf. Moodboard stickers store the sticker id and are drawn by the same code as the editors (also in export). Old boards that hold a plain emoji still draw.
- Thumbnails are rendered at 192 px.
- Not Android-built or device-tested; the maker, shelf and moodboard code in `app` have never been compiled.
