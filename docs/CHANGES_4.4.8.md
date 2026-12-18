# 4.4.8 – Your sticker collection; three studios removed

- **Sticker collection.** All 1,001 stickers from `sticker_collection_under_30mb.zip` are bundled (`assets/stickers/pack/`), in your 37 folders, which are the shelves: Blue aesthetic, Sage green, … Cutout letters, Reaction photos, Midnight journal. They are your own pictures, not re-drawn: a raster picture cannot be traced into vectors without changing it, so they are used exactly as supplied (cropped to the visible part, scaled to at most 620 px on the long side, WebP quality 80, centred on a 640 px square; 16.6 MB in total).
- **Shelf.** Tabs: All, Recent, Favourites, My stickers, the 37 folders, then Classic (the earlier drawn and emoji stickers). Search matches folder-and-number names (for example "planets 3"). Create (photo to sticker) is unchanged.
- **Removed completely:** Moodboard studio, Memory card maker and Triptych maker (screens, engines, icons, home cards and routes). The moodboard sticker code from 4.4.7 went with it.
- Sticker pictures are decoded when first shown and cached (40 MB limit), so opening the app does not read the collection.
- Not Android-built or device-tested. `PackAssetsTest` checks the folders (37, 1,001 pictures, unique names, under 20 MB).
