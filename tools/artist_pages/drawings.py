"""Every drawing of the mod, with its size, its use and what to keep. One line per drawing."""

import io
from collections import Counter
from pathlib import Path

from PIL import Image

import drawn_by_code as ui

MOD = Path(__file__).resolve().parents[2]
ASSETS = MOD / "src/main/resources/assets/guidingwind"
TEX = ASSETS / "textures"


def load(p):
    return Image.open(TEX / p).convert("RGBA")


# --- drawings that the game's files do not hold as such -------------------------------------------
def compass():
    f = [load(f"item/guiding_compass_{i:02d}.png") for i in range(32)]
    face, needle = Image.new("RGBA", (16, 16)), Image.new("RGBA", (16, 16))
    for x in range(16):
        for y in range(16):
            c = Counter(i.getpixel((x, y)) for i in f).most_common(1)[0][0]
            face.putpixel((x, y), c)
            if f[16].getpixel((x, y)) != c:
                needle.putpixel((x, y), f[16].getpixel((x, y)))
    return face, needle


def path(v):
    out = Image.new("RGBA", (64, 32))
    for i in range(32):
        out.alpha_composite(load(f"particle/wind_streak/wind_streak_{v * 32 + i}.png"))
    return out.point(lambda a: 255 if a else 0)


def strip(name, n, first=0):
    f = [load(f"particle/{name}_{i + first}.png") for i in range(n)]
    out = Image.new("RGBA", ((f[0].width + 2) * n - 2, f[0].height))
    for i, im in enumerate(f):
        out.paste(im, (i * (im.width + 2), 0))
    return out


def cell(i):
    return load("gui/grimoire_figures.png").crop(
        (i % 4 * 128, i // 4 * 128, i % 4 * 128 + 128, i // 4 * 128 + (117 if i == 11 else 128))
    )


face, needle = compass()
BOX = Image.new("RGBA", (16, 16), (150, 150, 150, 90))
G, P = "assets/guidingwind/textures/", "to draw/"
# (id, name, image, zoom, file, size, use, keep)
ITEMS = [
    (
        "I1",
        "Compass, without needle",
        face,
        6,
        P + "compass_face.png",
        "16 x 16",
        "The mod's main item, always in the player's hand.",
        "The rune (Raido, the rune of travel). Leave the middle free for the needle.",
    ),
    (
        "I2",
        "Compass needle",
        needle,
        6,
        P + "compass_needle.png",
        "16 x 16",
        "Points at the target. Drawn pointing up, over the compass.",
        "Red tip = direction. Only this position is needed: we make the 31 others and send them to you to check.",
    ),
    (
        "I3",
        "Bookmark",
        load("item/bookmark.png"),
        6,
        G + "item/bookmark.png",
        "16 x 16",
        "One bookmark per chapter of the book.",
        "Grey only. The game tints it, one colour per chapter.",
    ),
    (
        "I4",
        "Bookmark seam",
        load("item/bookmark_seam.png"),
        6,
        G + "item/bookmark_seam.png",
        "16 x 16",
        "Thread and ring over the bookmark. Not tinted.",
        "Must line up with I3.",
    ),
    (
        "I5",
        "Captured guide",
        load("item/captured_guide.png"),
        6,
        G + "item/captured_guide.png",
        "16 x 16",
        "A creature kept on a poster, as an item.",
        "Must look like the poster B6.",
    ),
    (
        "I6",
        "Wind Lasso",
        load("item/wind_lasso.png"),
        6,
        G + "item/wind_lasso.png",
        "16 x 16",
        "Captures creatures.",
        "Reads as a rope and as wind.",
    ),
    (
        "I7",
        "Ritual knife",
        BOX,
        6,
        G + "item/ritual_knife.png",
        "16 x 16",
        "NEW. A blade used on creatures to collect their soul. Uses the Minecraft iron sword for now.",
        "Handle at the bottom left, blade to the top right, like a sword.",
    ),
    (
        "I8",
        "Soul flask",
        BOX,
        6,
        G + "item/soul_flask.png",
        "16 x 16",
        "NEW. A bottle that stores souls. Uses the Minecraft experience bottle for now.",
        "Nothing.",
    ),
]


def book(n):
    return load(n).crop((0, 0, 320, 200))


BOOK = [
    (
        "B1",
        "Book",
        book("gui/grimoire.png"),
        0.75,
        G + "gui/grimoire.png",
        "512 x 256, drawing 320 x 200 at the top left",
        "Background of every page.",
        "Text covers both pages: keep them light and calm. Spine in the middle, same outline. The game darkens it slightly.",
    ),
    (
        "B2",
        "Book, far dimensions",
        book("gui/grimoire_away.png"),
        0.75,
        G + "gui/grimoire_away.png",
        "same as B1",
        "Replaces B1 in every other dimension. The game tints it.",
        "Same page and spine positions as B1.",
    ),
    (
        "B3",
        "Book, Nether",
        book("gui/dimension/minecraft/the_nether.png"),
        0.75,
        G + "gui/dimension/minecraft/the_nether.png",
        "same as B1",
        "Replaces B1 in the Nether.",
        "Same page and spine positions as B1.",
    ),
    (
        "B4",
        "Glowing edge",
        book("gui/grimoire_sparks.png"),
        0.75,
        G + "gui/grimoire_sparks.png",
        "same as B1",
        "Embers along the torn edge of B2, coloured by the game.",
        "White and grey only. Must follow the edge of B2.",
    ),
    (
        "B5",
        "Leather",
        load("gui/leather.png"),
        1.2,
        G + "gui/leather.png",
        "128 x 128",
        "Background of the settings screens.",
        "Repeats in every direction with no visible seam. Dark: light text goes on top.",
    ),
    (
        "B6",
        "Poster",
        load("gui/poster.png"),
        2.2,
        G + "gui/poster.png",
        "64 x 64",
        "Paper behind each creature on the guides board.",
        "Pin at the top. Middle free for the creature, bottom 14 pixels free for its name.",
    ),
]
NAMES = [
    "Structures",
    "Biomes",
    "Groups",
    "Missions",
    "Bestiary",
    "Atlas",
    "Divination",
    "Caves",
    "Astronomy",
    "Aircraft",
    "Wind (any other chapter)",
    "Frame of the picture",
    "Dimensions",
]
FIGS = [(f"F{i + 1}", n, cell(i)) for i, n in enumerate(NAMES)]
PARTS = [
    (
        "P1",
        "Firefly",
        strip("firefly/firefly", 8),
        2,
        G + "particle/firefly/firefly_0 to _7.png",
        "16 x 16, 8 frames",
        "Shows the way in caves. 0.15 s per frame, loops.",
        "Small bright centre, soft halo.",
    ),
    (
        "P2",
        "Footprint",
        strip("footprint/footprint", 8),
        2,
        G + "particle/footprint/footprint_0 to _7.png",
        "16 x 16, 8 frames",
        "Flat on the ground, when tracking a creature. 0.15 s per frame, loops.",
        "Toes toward the top. The rim breathes from frame to frame.",
    ),
    (
        "P3",
        "Footprint glow",
        strip("footprint/footprint_glow", 8),
        2,
        G + "particle/footprint/footprint_glow_0 to _7.png",
        "16 x 16, 8 frames",
        "Outline of P2, stacked upward to make a glow.",
        "Same frames and outline as P2.",
    ),
    (
        "P4",
        "Mist",
        strip("mist/mist", 4),
        2,
        G + "particle/mist/mist_0 to _3.png",
        "32 x 32, 4 frames",
        "Low mist drifting toward the target. 0.6 s per frame, loops.",
        "Grey, half transparent.",
    ),
    (
        "P5",
        "Dust ball",
        strip("dust_ball/dust_ball", 8),
        2,
        G + "particle/dust_ball/dust_ball_0 to _7.png",
        "16 x 16, 8 frames",
        "Rolls along the ground in dry places.",
        "The 8 frames make one full turn.",
    ),
]
WIND = [(f"W{v + 1}", f"Wind path {v + 1}", path(v), 3, P + f"wind_path_{v + 1}.png", "64 x 32") for v in range(5)]
UI, ICONS, LOCK, LOCK_COLOURS = ui.elements()
ALL = [(r[0], r[1]) for r in ITEMS + BOOK + FIGS + PARTS + WIND] + [("L1", "Logo")] + [(r[0], r[1]) for r in UI]


def dark(im):
    """Pale or see-through drawings are shown on a dark ground."""
    px = [p for p in im.getdata() if p[3] > 8]
    return (
        bool(px)
        and im.getextrema()[3][0] < 255
        and (sum(max(p[:3]) for p in px) / len(px) > 205 or max(p[3] for p in px) < 200)
    )


def png(im, k, back=True):
    w, h = max(1, round(im.width * k * 3)), max(1, round(im.height * k * 3))
    big = im.resize((w, h), Image.NEAREST if k >= 1 else Image.LANCZOS)
    if back:
        bg = Image.new("RGBA", (w, h))
        a, b = ((62, 66, 74, 255), (52, 56, 63, 255)) if dark(im) else ((205, 205, 205, 255), (188, 188, 188, 255))
        sq = Image.new("RGBA", (48, 48), a)
        sq.paste(b, (0, 0, 24, 24))
        sq.paste(b, (24, 24, 48, 48))
        for x in range(0, w, 48):
            for y in range(0, h, 48):
                bg.paste(sq, (x, y))
        bg.alpha_composite(big)
        big = bg
    o = io.BytesIO()
    big.convert("RGB").save(o, "PNG")
    return o.getvalue(), w / 3, h / 3
