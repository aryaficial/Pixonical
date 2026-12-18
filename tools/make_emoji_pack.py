#!/usr/bin/env python3
"""Converts a chosen set of Twemoji drawings (CC BY 4.0) from the TeX Live `twemojis` PDF into the
app's compact vector pack. Needs poppler's pdftocairo and the TeX Live package `twemojis` (v1.3.1, Twemoji 14.0.1).
Run from the project folder:
    python3 tools/make_emoji_pack.py image-engine/src/main/assets/stickers/twemoji.txt"""
import re, subprocess, sys, xml.etree.ElementTree as ET
from concurrent.futures import ThreadPoolExecutor

TEX = '/usr/share/texlive/texmf-dist/tex/latex/twemojis/'
PAGES = {name: int(page) for page, name in
         re.findall(r'\\defineTwemoji\{(\d+)\}\{(.*?)\}%', open(TEX + 'twemojis.sty').read())}

# group -> (categories, "code Name, code Name, ...")
GROUPS = [
 ("EMOJI", "1f600 Grinning, 1f601 Beaming, 1f602 Tears of joy, 1f923 Rolling laughing, 1f60a Blushing smile, 1f607 Angel face, 1f643 Upside down, 1f60d Heart eyes, 1f970 Smiling with hearts, 1f618 Blowing a kiss, 1f61c Winking tongue, 1f92a Zany, 1f929 Star struck, 1f973 Party face, 1f60e Sunglasses cool, 1f913 Nerd, 1f917 Hugging, 1f92b Shushing, 1f914 Thinking, 1f928 Raised eyebrow, 1f610 Neutral, 1f611 Expressionless, 1f636 No mouth, 1f644 Eye roll, 1f60f Smirk, 1f62c Grimace, 1f62e Surprised, 1f632 Astonished, 1f633 Flushed, 1f97a Pleading, 1f622 Crying, 1f62d Sobbing, 1f631 Screaming, 1f621 Angry, 1f92c Cursing, 1f624 Huffing, 1f634 Sleeping, 1f971 Yawning, 1f912 Feeling ill, 1f975 Hot face, 1f976 Cold face, 1f974 Woozy, 1f92f Mind blown, 1f920 Cowboy"),
 ("EMOJI,FUNNY", "1f608 Little devil, 1f480 Skull, 1f47b Ghost, 1f47d Alien, 1f916 Robot, 1f4a9 Poo, 1f921 Clown, 1f47e Pixel monster, 1f383 Pumpkin face"),
 ("ANIMALS,FUNNY", "1f648 See no evil monkey, 1f649 Hear no evil monkey, 1f64a Speak no evil monkey"),
 ("ANIMALS,CAT_MEMES", "1f63a Grinning cat, 1f638 Beaming cat, 1f639 Laughing cat, 1f63b Heart eyes cat, 1f63c Smirking cat, 1f63d Kissing cat, 1f640 Shocked cat, 1f63f Crying cat, 1f63e Pouting cat, 1f431 Cat face"),
 ("ANIMALS,DOG_MEMES", "1f436 Dog face, 1f429 Poodle, 1f415 Dog"),
 ("ANIMALS,CUTE", "1f43c Panda, 1f428 Koala, 1f438 Frog, 1f98a Fox, 1f42f Tiger, 1f981 Lion, 1f42e Cow, 1f437 Pig, 1f439 Hamster, 1f430 Rabbit face, 1f43b Bear, 1f435 Monkey face, 1f414 Chicken, 1f427 Penguin, 1f425 Baby chick, 1f986 Duck, 1f989 Owl, 1f99d Raccoon, 1f994 Hedgehog, 1f9a5 Sloth, 1f422 Turtle, 1f419 Octopus, 1f420 Tropical fish, 1f433 Whale, 1f41d Bee, 1f41e Ladybird, 1f984 Unicorn, 1f43e Paw prints, 1f996 T rex, 1f988 Shark"),
 ("BUTTERFLIES,ANIMALS", "1f98b Blue butterfly"),
 ("SOCIAL", "1f44d Thumbs up, 1f44e Thumbs down, 1f44f Clapping, 1f64c Raised hands, 1f64f Folded hands, 1f91d Handshake, 270c Peace hand, 1f91e Fingers crossed, 1f91f Love you hand, 1f919 Call me, 1f4aa Flexed arm, 1f44b Waving hand, 1f449 Pointing right, 1f448 Pointing left, 1f446 Pointing up, 1f447 Pointing down, 1f440 Eyes, 1f4af Hundred, 1f525 Fire, 1f389 Party popper, 1f38a Confetti ball, 1f4ac Speech balloon, 1f4ad Thought balloon, 1f5ef Angry bubble, 1f4a5 Collision, 1f4a2 Anger mark, 1f4a6 Sweat drops, 1f4a4 Zzz, 2757 Exclamation, 2753 Question"),
 ("HEARTS", "2764 Red heart, 1f495 Two hearts, 1f496 Sparkling heart, 1f497 Growing heart, 1f493 Beating heart, 1f49e Revolving hearts, 1f498 Heart with dart, 1f49d Heart with ribbon, 1f494 Cracked heart, 1f9e1 Orange heart, 1f49b Yellow heart, 1f49a Green heart, 1f499 Blue heart, 1f49c Purple heart, 1f5a4 Black heart, 1f90d White heart, 1f90e Brown heart, 1f49f Heart badge, 1f48c Love note"),
 ("STARS", "2b50 Star, 1f31f Glowing star, 2728 Sparkles, 1f4ab Dizzy star, 1f320 Shooting star, 1f30c Milky way"),
 ("FOOD", "1f355 Pizza, 1f354 Burger, 1f35f Fries, 1f32d Hot dog, 1f32e Taco, 1f32f Burrito, 1f363 Sushi, 1f35c Noodle bowl, 1f35d Spaghetti, 1f35b Curry rice, 1f95f Dumpling, 1f369 Doughnut, 1f36a Cookie, 1f382 Birthday cake, 1f370 Cake slice, 1f9c1 Cupcake, 1f36b Chocolate, 1f36c Candy, 1f36d Lollipop, 1f366 Soft ice cream, 1f368 Ice cream, 1f353 Strawberry, 1f352 Cherry pair, 1f349 Watermelon, 1f34c Banana, 1f34d Pineapple, 1f951 Avocado, 1f34b Lemon, 1f34a Orange fruit, 1f34e Apple, 1f351 Peach, 1f96d Mango, 2615 Hot drink, 1f9cb Bubble tea, 1f964 Soda cup, 1f379 Tropical drink, 1f375 Green tea, 1f95e Pancakes, 1f950 Croissant, 1f373 Fried egg"),
 ("OBJECTS", "1f4a1 Light bulb, 1f526 Torch, 1f52e Crystal ball, 1f48e Gemstone, 1f451 Royal crown, 1f453 Glasses, 1f576 Shades, 1f45f Sneaker, 1f45c Handbag, 1f484 Lipstick, 1f381 Gift, 1f388 Balloon, 23f0 Alarm clock, 1f511 Key, 1f512 Padlock, 1f4b0 Money bag, 2708 Aeroplane, 1f680 Rocket, 1f697 Car, 1f6b2 Bicycle, 1f6f9 Skateboard, 26bd Football, 1f3c0 Basketball, 1f3cf Cricket bat, 1f3c6 Trophy, 1f9f8 Teddy bear, 1fa84 Magic wand, 1f50d Magnifier, 1f4a3 Cartoon bomb"),
 ("OBJECTS,RETRO", "1f4f7 Camera, 1f4f8 Flash camera, 1f4fc Videotape, 1f4be Diskette, 1f4bf Disc, 1f4f1 Phone, 1f4bb Laptop, 1f579 Joystick, 1f3ae Video game, 1f3a7 Headphone set, 1f3a4 Microphone, 1f3b8 Guitar, 1f4fb Radio, 1f4fa Television, 1f4de Handset, 1f3a5 Movie camera, 1f39e Film frames"),
 ("OBJECTS,SCRAPBOOK", "1f4cc Pin, 1f4ce Clip, 2702 Scissors, 270f Pencil, 1f58d Crayon, 1f4d6 Open book, 1f4da Books, 1f4dd Memo, 1f516 Bookmark, 1f3f7 Label"),
 ("DECORATIVE", "1f380 Ribbon bow, 1f3b5 Music note, 1f3b6 Music notes, 1f451 Royal crown, 1f48d Ring, 1f4cd Map pin, 1f6a9 Red flag"),
 ("SEASONAL", "1f384 Christmas tree, 1f385 Santa, 26c4 Snowman, 2744 Snowflake, 1f386 Fireworks, 1f387 Sparkler, 1f9e8 Firecracker, 1fa94 Oil lamp, 1f56f Candle, 1f423 Hatching chick, 1f95a Egg, 1f337 Tulip, 1f338 Blossom, 1f33b Sunflower, 1f339 Rose, 1f490 Bouquet, 1f342 Fallen leaves, 1f341 Maple leaf, 2600 Bright sun, 1f308 Rainbow arc, 1f30a Wave, 1f3d6 Beach, 26f1 Parasol, 1f319 Crescent moon, 1f9e3 Scarf, 1f9e4 Gloves, 1f36f Honey pot, 1f940 Wilted flower, 1f340 Four leaf clover, 1f332 Pine tree, 1f334 Palm tree, 1f335 Cactus"),
]

def colour(fill, opacity):
    r, g, b = [round(float(v) * 2.55) for v in re.findall(r'([\d.]+)%', fill)]
    a = round(float(opacity) * 255)
    return '%02X%02X%02X%02X' % (a, r, g, b)

def convert(code):
    svg = subprocess.run(['pdftocairo', '-f', str(PAGES[code]), '-l', str(PAGES[code]), '-svg', TEX + 'all-twemojis.pdf', '-'],
                         check=True, capture_output=True).stdout
    root = ET.fromstring(svg)
    size = float(root.get('viewBox').split()[2])
    lines = []
    for el in root:
        assert el.tag.endswith('path'), (code, el.tag)
        assert not el.get('transform') and not el.get('stroke'), code
        out = []
        for token in el.get('d').split():
            if token in 'MLCZ' and len(token) == 1: out.append(token)
            else:
                # tenths of a unit in a 200 box, with a 12 unit margin for the sticker border
                out.append(str(round((12 + float(token) * 176 / size) * 10)))
        d = ' '.join(out)
        d = re.sub(r'Z M -?\d+ -?\d+$', 'Z', d)  # trailing no-op move cairo adds
        rule = 'E' if el.get('fill-rule') == 'evenodd' else 'N'
        lines.append('%s %s %s' % (colour(el.get('fill'), el.get('fill-opacity')), rule, d))
    return lines

entries, seen = [], set()
for categories, items in GROUPS:
    for item in items.split(', '):
        code, name = item.split(' ', 1)
        if code in seen: continue
        seen.add(code); entries.append((code, name, categories))
missing = [c for c, _, _ in entries if c not in PAGES]
if missing: sys.exit('missing ' + ' '.join(missing))
with ThreadPoolExecutor(8) as pool: shapes = list(pool.map(convert, [e[0] for e in entries]))
with open(sys.argv[1], 'w') as f:
    for (code, name, categories), lines in zip(entries, shapes):
        f.write('@emoji_%s|%s|%s\n%s\n' % (code, name, categories, '\n'.join(lines)))
with open('docs/emoji_stickers.tsv', 'w') as f:
    for code, name, categories in entries: f.write('emoji_%s\t%s\tU+%s\t%s\n' % (code, name, code.upper(), categories))
print(len(entries), 'emoji')
