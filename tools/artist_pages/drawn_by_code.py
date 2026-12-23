"""The parts of the book that the game draws with rectangles (buttons, ribbons, frames): a picture and the same thing in CSS.

Named colours and small drawings are read from the Java code. The other values are searched there, and the script stops if one
is gone: the part has changed, so correct its picture and CSS here."""

import re
from pathlib import Path
from PIL import Image

SRC = Path(__file__).resolve().parents[2] / "src/main/java/com/repit/guidingwind/client/screen"


def java(n):
    return (SRC / f"{n}.java").read_text(encoding="utf8")


FILES = [
    SRC / f"{n}.java"
    for n in (
        "Ink",
        "Bookmark",
        "Leather",
        "CompassScreen",
        "BookCover",
        "BookMenu",
        "Suggestions",
        "Ribbons",
        "ListPage",
        "SplitPage",
        "PreviewView",
        "PosterSheet",
        "PosterBoard",
    )
]
ink = java("Ink")
C = {n: int(v, 16) for n, v in re.findall(r"\b([A-Z_]+) = 0x([0-9A-F]{8})\b", ink)}


def art(file, name):
    b = re.search(r"String\[\] " + name + r" = \{(.*?)\}", java(file), re.S)[1]
    return re.findall(r'"([^"]*)"', b)


def dyes():
    t = java("Bookmark")
    return {
        n: [int(x, 16) for x in re.findall(r"0x([0-9A-F]{8})", v)]
        for n, v in re.findall(r"\b([A-Z]+) = \{([^}]*)\}", t)
        if "0x" in v
    }


def there(file, *values):
    t = (java(file) + ink).upper()  # shared colours have a name in Ink
    for v in values:
        assert (
            f"0X{v:08X}" in t
        ), f"{file}.java and Ink.java no longer use 0x{v:08X}: correct its part in tools/artist_pages/drawn_by_code.py"


def css(c):
    a = c >> 24 & 255
    return f"#{c & 0xFFFFFF:06X}" + ("" if a == 255 else f"{a:02X}")


def shade(c, k):
    return c & 0xFF000000 | sum(min(255, int((c >> s & 255) * k)) << s for s in (16, 8, 0))


K = {n: float(v) for n, v in re.findall(r"\b(TOP|LEFT|BOTTOM|RIGHT) = ([\d.]+)f", ink)}
PAPER = [float(x) for x in re.search(r"PAPER = \{([^}]*)\}", ink)[1].replace("f", "").split(",")]
COVER = [float(x) for x in re.search(r"COVER = \{([^}]*)\}", ink)[1].replace("f", "").split(",")]


def tone(c, by):
    return (
        c & 0xFF000000 | int((c >> 16 & 255) * by[0]) << 16 | int((c >> 8 & 255) * by[1]) << 8 | int((c & 255) * by[2])
    )


class Draw:
    """g.fill of the game, on a piece of page."""

    def __init__(s, w, h, back=0xFF9C8968):
        s.im = Image.new("RGBA", (w, h), s.c(back))

    @staticmethod
    def c(c):
        return (c >> 16 & 255, c >> 8 & 255, c & 255, c >> 24 & 255)

    def fill(s, x0, y0, x1, y1, c):
        if x1 <= x0 or y1 <= y0:
            return
        s.im.alpha_composite(Image.new("RGBA", (x1 - x0, y1 - y0), s.c(c)), (x0, y0))

    def outline(s, x0, y0, x1, y1, c):
        s.fill(x0, y0, x1, y0 + 1, c)
        s.fill(x0, y1 - 1, x1, y1, c)
        s.fill(x0, y0 + 1, x0 + 1, y1 - 1, c)
        s.fill(x1 - 1, y0 + 1, x1, y1 - 1, c)

    def raised(s, x0, y0, x1, y1, f, lit):
        s.fill(x0 + 1, y1, x1 + 1, y1 + 1, 0x70000000)
        s.fill(x1, y0 + 1, x1 + 1, y1, 0x70000000)
        s.outline(x0, y0, x1, y1, C["LIT"] if lit else 0xFF24130A)
        s.fill(x0 + 1, y0 + 1, x1 - 1, y1 - 1, f)
        s.fill(x0 + 1, y0 + 1, x1 - 1, y0 + 2, shade(f, K["TOP"]))
        s.fill(x0 + 1, y0 + 2, x0 + 2, y1 - 1, shade(f, K["LEFT"]))
        s.fill(x0 + 2, y1 - 2, x1 - 1, y1 - 1, shade(f, K["BOTTOM"]))
        s.fill(x1 - 2, y0 + 2, x1 - 1, y1 - 2, shade(f, K["RIGHT"]))

    def pixels(s, a, x, y, c):
        for r, l in enumerate(a):
            for i, ch in enumerate(l):
                if ch == "#":
                    s.fill(x + i, y + r, x + i + 1, y + r + 1, c)


def page_colour():
    im = (
        Image.open(SRC.parents[4].parent / "resources/assets/guidingwind/textures/gui/grimoire.png")
        .convert("RGB")
        .crop((190, 60, 280, 150))
        .resize((1, 1), Image.BOX)
        .getpixel((0, 0))
    )
    return 0xFF000000 | sum(int(v * k) << sh for v, k, sh in zip(im, PAPER, (16, 8, 0)))


def button_css(sel, f, text):
    return [
        f"{sel} {{",
        "  height: 16px; padding: 0 6px;",
        f"  color: {css(text)}; background: {css(f)};",
        "  border: 1px solid #24130A;",
        f"  box-shadow: inset 0 1px {css(shade(f, K['TOP']))}, inset 1px 0 {css(shade(f, K['LEFT']))},",
        f"    inset 0 -1px {css(shade(f, K['BOTTOM']))}, inset -1px 0 {css(shade(f, K['RIGHT']))},",
        "    1px 1px #00000070;",
        "}",
    ]


def elements():
    """(id, name, picture, zoom, css lines, use, keep)"""
    page = page_colour()
    D = lambda w, h: Draw(w, h, page)
    out = []
    there("Ink", 0x70000000, 0xFF24130A, 0xFF8A6A34, 0xFF3A2414, 0x59301C0E, 0x40301C0E)
    # buttons
    d = D(112, 24)
    d.raised(3, 4, 53, 20, C["STRIP"], False)
    d.raised(58, 4, 108, 20, C["STRIP"], True)
    out.append(
        (
            "U1",
            "Button",
            d.im,
            1.5,
            button_css(".button", C["STRIP"], C["INK"]) + [f".button:hover {{ border-color: {css(C['LIT'])}; }}"],
            "Folded sections of the lists, choices on the right page, settings screens. Left: at rest. Right: under the mouse.",
            "Must look raised. Gold edge = under the mouse.",
        )
    )
    there("CompassScreen", 0xFFFFEBD2, 0xFF3C3228, 0xFFDCCFB8)
    d = D(112, 24)
    d.raised(3, 4, 53, 20, C["WAX"], False)
    d.raised(58, 4, 108, 20, C["WAX_HOVER"], True)
    out.append(
        (
            "U2",
            "Main button",
            d.im,
            1.5,
            button_css(".button-main", C["WAX"], 0xFFFFEBD2)
            + [f".button-main:hover {{ background: {css(C['WAX_HOVER'])}; border-color: {css(C['LIT'])}; }}"],
            "The one important action of a page: Begin journey, pay, choose a guide. Colour of sealing wax.",
            "Red, only for this button.",
        )
    )
    d = D(112, 24)
    d.fill(3, 4, 53, 20, 0xFF3C3228)
    d.fill(4, 5, 52, 19, C["GREY"])
    out.append(
        (
            "U3",
            "Locked button",
            d.im,
            1.5,
            [
                ".button-locked {",
                "  height: 16px; padding: 0 6px;",
                f"  color: #DCCFB8; background: {css(C['GREY'])};",
                "  border: 1px solid #3C3228;",
                "}",
            ],
            "Too expensive, or not allowed.",
            "Flat: no light edge, no shadow.",
        )
    )
    # surfaces
    sh = int(re.search(r"SHEET = 0x([0-9A-F]{8})", ink)[1], 16)
    d = D(112, 40)
    d.fill(6, 6, 106, 34, sh)
    d.outline(5, 5, 107, 35, 0xFF3A2414)
    d.fill(6, 6, 106, 7, 0x59301C0E)
    d.fill(6, 7, 7, 34, 0x40301C0E)
    out.append(
        (
            "U4",
            "Sheet",
            d.im,
            1.5,
            [
                ".sheet {",
                f"  background: {css(sh)};",
                "  box-shadow: 0 0 0 1px #3A2414,",
                "    inset 0 1px #301C0E59, inset 1px 0 #301C0E40;",
                "}",
            ],
            "Light paper sunk into the page, under everything there is to read: list, description, search.",
            "Light and plain: dark text goes on top.",
        )
    )
    d = D(112, 24)
    d.fill(3, 3, 109, 16, C["BAND"])
    d.fill(3, 15, 109, 16, 0xFF8A6A34)
    out.append(
        (
            "U5",
            "Title band",
            d.im,
            1.5,
            [
                ".band {",
                f"  color: {css(C['CREAM'])}; background: {css(C['BAND'])};",
                "  box-shadow: inset 0 -1px #8A6A34;",
                "}",
            ],
            f"Behind the name of the chapter and of the place. Prices: green {css(C['BAND_GREEN'])}, red {css(C['BAND_RED'])}, hearts {css(C['BAND_HEART'])}.",
            "Dark: light text goes on top. Thin brass line below.",
        )
    )
    # list
    there("SplitPage", 0x50FFF3CE)
    there("ListPage", 0x50482A12, 0x70482A12, 0x99603C1E, 0x66301C0E, 0xFFB08A48, 0xFFE6CC8C)
    d = D(136, 64)
    d.fill(4, 4, 132, 60, sh)
    d.fill(5, 4, 122, 18, 0x50482A12)
    d.fill(5, 18, 122, 19, 0x99603C1E)
    d.fill(7, 21, 122, 38, 0x50FFF3CE)
    d.fill(4, 39, 122, 56, C["BAND"])
    d.fill(4, 39, 6, 56, C["GOLD"])
    d.fill(125, 4, 130, 60, 0x66301C0E)
    d.fill(125, 10, 130, 30, 0xFF24130A)
    d.fill(126, 11, 129, 29, 0xFFB08A48)
    d.fill(126, 11, 127, 29, 0xFFE6CC8C)
    out.append(
        (
            "U6",
            "List",
            d.im,
            1.25,
            [
                ".section { height: 14px; background: #482A1250;",
                "  border-bottom: 1px solid #603C1E99; }",
                ".section:hover { background: #482A1270; }",
                ".row { height: 17px; }",
                ".row:hover { background: #FFF3CE50; }",
                f".row.chosen {{ color: {css(C['CREAM'])}; background: {css(C['BAND'])};",
                f"  box-shadow: inset 2px 0 {css(C['GOLD'])}; }}",
                ".scrollbar { width: 5px; background: #301C0E66; }",
                ".scrollbar .knob { background: #B08A48; border: 1px solid #24130A;",
                "  box-shadow: inset 1px 0 #E6CC8C; }",
                f".scrollbar .knob:active {{ background: {css(C['GOLD'])}; }}",
            ],
            "Left page. From top to bottom: open section, line under the mouse, chosen line. Right: scroll bar, a brass knob in a groove.",
            "The chosen line is in negative: light on dark.",
        )
    )
    # ribbons
    fam = [
        ("PLACES", "places: structures, biomes, groups, missions, atlas, guides"),
        ("LIVING", "bestiary"),
        ("HIDDEN", "divination, caves"),
        ("SKY", "astronomy, aircraft"),
        ("NETHER", "dimensions"),
        ("SETTINGS", "settings"),
        ("FADED", "nothing in the chapter"),
    ]
    dy = dyes()
    W, L = 18, 28
    d = D(7 * 21 + 4, 34)
    for i, (n, _) in enumerate(fam):
        c, X = dy[n], 4 + i * 21
        f = lambda u0, v0, u1, v1, col: d.fill(X + v0, 4 + u0, X + v1, 4 + u1, col)
        f(0, 1, L, W - 1, c[4])
        f(1, 0, L, W, c[4])
        f(1, 1, L, W - 1, c[1])
        f(2, W - 2, L, W - 1, c[3])
        f(1, 1, 2, W - 2, c[0])
        f(1, 1, L, 2, c[0])
        for r in range(2, L):
            for q in range(2, W - 2):
                h = (r * 73856093 ^ q * 19349663 ^ 10 * 83492791) & 0xFFFFFFFF
                h = h >> 7 & 15
                if h < 4:
                    f(r, q, r + 1, q + 1, c[0 if h == 0 else 2])
        for q in range(3, W - 3, 3):
            f(19, q, 20, q + 2, c[0])
            f(20, q, 21, q + 2, c[3])
    p = dy["PLACES"]
    out.append(
        (
            "U7",
            "Ribbons",
            d.im,
            1.1,
            [
                ".ribbon {",
                "  width: 18px; height: 22px; /* 6px higher under the mouse */",
                f"  background: {css(p[1])}; border: 1px solid {css(p[4])}; border-bottom: 0;",
                "  border-radius: 1px 1px 0 0;",
                f"  box-shadow: inset 0 1px {css(p[0])}, inset 1px 0 {css(p[0])}, inset -1px 0 {css(p[3])};",
                "}",
                "/* light, middle, grain, dark, outline */",
            ]
            + [f"/* {n.lower():8} {' '.join(css(x) for x in dy[n])} */" for n, _ in fam],
            "Bookmarks round the book, one per chapter, with the icon of the chapter (16 x 16) at the tip. Left to right: "
            + "; ".join(t for _, t in fam)
            + ".",
            "Worn leather, a seam under the icon, one dye per family. Turned on the other edges of the book.",
        )
    )
    there("Ribbons", 0xFFE0B860, 0xFF7A643C, 0xFF0C0503)
    d = Draw(48, 20, tone(0xFF3A2010, COVER))
    for X, c in ((4, 0xFF7A643C), (26, 0xFFE0B860)):
        d.outline(X, 6, X + 18, 13, c)
        d.fill(X + 1, 7, X + 17, 12, 0xFF0C0503)
    out.append(
        (
            "U8",
            "Empty slot",
            d.im,
            2,
            [
                ".slot { width: 18px; height: 7px;",
                "  background: #0C0503; border: 1px solid #7A643C; }",
                ".slot:hover, .slot.ready { border-color: #E0B860; }",
            ],
            "A slit in the cover, where a bookmark is missing. Blinks gold when the player carries it.",
            "Dark inside, brass edge.",
        )
    )
    # menus
    there("BookMenu", 0x55000000, 0xFFE2CE9E, 0x33603C1E)
    d = D(112, 44)
    d.fill(6, 6, 104, 42, 0x55000000)
    d.fill(4, 4, 102, 40, C["INK"])
    d.fill(5, 5, 101, 39, 0xFFE2CE9E)
    d.fill(5, 22, 101, 38, 0x33603C1E)
    out.append(
        (
            "U9",
            "Small menu",
            d.im,
            1.5,
            [
                ".menu {",
                f"  background: #E2CE9E; border: 1px solid {css(C['INK'])};",
                "  box-shadow: 2px 2px #00000055;",
                "}",
                ".menu .line { height: 16px; }",
                f".menu .line:hover {{ color: {css(C['INK_RED'])}; background: #603C1E33; }}",
                f"/* mods proposed under the search: same, border {css(C['INK_SOFT'])}, no shadow */",
            ],
            "Opened by the settings ribbon.",
            "Lighter than the page: it floats above the book.",
        )
    )
    # settings screens
    there(
        "Leather",
        0xFF160A06,
        0xFF8A6A34,
        0xFFE0B860,
        0xFF4A3020,
        0xFF1A0E08,
        0xFF3A2416,
        0xFF3A2810,
        0xFFB08A48,
        0xFFE6CC8C,
    )
    hide = Image.open(SRC.parents[4].parent / "resources/assets/guidingwind/textures/gui/leather.png").convert("RGBA")
    d = Draw(112, 44)
    d.im.paste(hide.crop((0, 0, 112, 44)), (0, 0))
    d.outline(0, 0, 112, 44, 0xFF160A06)
    d.outline(2, 2, 110, 42, 0xFF8A6A34)
    out.append(
        (
            "U10",
            "Leather panel",
            d.im,
            1.5,
            [
                ".panel {",
                "  background: url(leather.png); /* B5, repeated */",
                "  border: 1px solid #160A06;",
                "  outline: 1px solid #8A6A34; outline-offset: -3px;",
                "}",
            ],
            "Settings screens. The leather is the texture B5, the gold line is drawn by the code.",
            "Gilded line, 2 pixels from the edge.",
        )
    )
    d = Draw(112, 48)
    d.im.paste(hide.crop((0, 0, 112, 48)), (0, 0))
    for Y, lit in ((3, False), (26, True)):
        x, x1, y1, k = 4, 108, Y + 19, 60
        d.fill(x, Y, x1, y1, 0xFF8A6A34 if lit else 0xFF4A3020)
        d.fill(x + 1, Y + 1, x1 - 1, y1 - 1, 0xFF1A0E08)
        d.fill(x + 1, Y + 1, k, y1 - 1, 0xFF3A2416)
        d.fill(k, Y + 1, k + 6, y1 - 1, 0xFF3A2810)
        d.fill(k + 1, Y + 2, k + 5, y1 - 2, 0xFFE0B860 if lit else 0xFFB08A48)
        d.fill(k + 1, Y + 2, k + 2, y1 - 2, 0xFFE6CC8C)
    out.append(
        (
            "U11",
            "Slider",
            d.im,
            1.5,
            [
                ".slider { height: 19px; background: #1A0E08; border: 1px solid #4A3020; }",
                ".slider:hover { border-color: #8A6A34; }",
                ".slider .filled { background: #3A2416; }",
                ".slider .knob { width: 6px; background: #B08A48; border: 1px solid #3A2810;",
                "  box-shadow: inset 1px 0 #E6CC8C; }",
                ".slider:hover .knob { background: #E0B860; }",
            ],
            "Settings screens. Top: at rest. Bottom: under the mouse. The label is written over it, in "
            + css(C["CREAM"])
            + ".",
            "A groove in the leather, a brass knob.",
        )
    )
    # the book as an object
    there("BookCover", 0xFF3A2010, 0xFF24130A, 0xFFE6D5AE, 0xFFC8B285, 0xFF2A170C, 0xFF24160C, 0xFF4A3220)
    lea, low, a, b, sp = (
        tone(0xFF3A2010, COVER),
        tone(0xFF24130A, COVER),
        tone(0xFFE6D5AE, PAPER),
        tone(0xFFC8B285, PAPER),
        tone(0xFF2A170C, COVER),
    )
    d = Draw(120, 24, 0xFF6B7A5A)
    d.fill(4, 0, 116, 18, lea)
    d.fill(4, 17, 116, 18, low)
    for i in range(4):
        c = b if i & 1 else a
        d.fill(10, 11 + i, 58, 12 + i, c)
        d.fill(62, 11 + i, 110, 12 + i, c)
    d.fill(58, 11, 62, 16, sp)
    out.append(
        (
            "U12",
            "Thickness of the book",
            d.im,
            1.5,
            [
                f".cover-back {{ background: {css(lea)}; box-shadow: inset 0 -1px {css(low)}; }}",
                ".page-edges { height: 4px;",
                f"  background: repeating-linear-gradient({css(a)} 0 1px, {css(b)} 1px 2px); }}",
                f".spine {{ width: 4px; height: 5px; background: {css(sp)}; }}",
            ],
            "Under the bottom edge of B1: back cover, edges of the pages, spine. The book moves a little with the mouse and casts a shadow (#00000055).",
            "Thin lines = stacked pages.",
        )
    )
    # small drawings
    lock = art("PreviewView", "LOCK")
    pal = {k: int(v, 16) for k, v in re.findall(r"case '(\w)' -> 0x([0-9A-F]{8})", java("PreviewView"))}
    d = D(128, 24)
    x = 4
    icons = [
        ("settings", art("Ink", "GEAR")),
        ("favourite", art("Ink", "STAR")),
        ("sort", art("PosterBoard", "SORT")),
        ("guide settings", art("PosterSheet", "GEAR")),
        ("delete", art("PosterSheet", "BIN")),
    ]
    for n, a_ in icons:
        d.fill(x - 1, 3, x + 13, 19, C["BAND"])
        d.pixels(a_, x + (12 - len(a_[0])) // 2, 11 - len(a_) // 2, C["GOLD"] if n == "favourite" else C["CREAM"])
        x += 18
    for r, l in enumerate(lock):
        for i, ch in enumerate(l):
            if ch in pal:
                d.fill(x + 4 + i, 3 + r, x + 5 + i, 4 + r, pal[ch])
    out.append(
        (
            "U13",
            "Small icons",
            d.im,
            1.35,
            [f"{n:15} {len(a_[0])} x {len(a_)}, one colour" for n, a_ in icons]
            + [
                f"{'locked':15} {len(lock[0])} x {len(lock)}",
                "/* padlock: " + " ".join(css(v) for v in list(pal.values())[:4]),
                "            " + " ".join(css(v) for v in list(pal.values())[4:]) + " */",
                f"/* at rest {css(C['CREAM'])}, favourite {css(C['GOLD'])} */",
            ],
            "Left to right: " + ", ".join(n for n, _ in icons) + ", locked place.",
            'One flat colour, chosen by the game, except the padlock. As PNG in "to draw/icons".',
        )
    )
    # porthole
    there("PreviewView", 0xFF1B1D22, 0xFF14161A, 0xFFC4CAD3, 0xFF3A3E46, 0xFF7F8691, 0xFF5E646E, 0xFF8A5530, 0xFFF0B27A)
    d = Draw(128, 117, 0xFF2C5A7A)
    T, R = 7, 6
    X1, Y1 = 128, 117
    for y in range(Y1):
        for x in range(X1):
            o = min(x, X1 - 1 - x, y, Y1 - 1 - y)
            dx = max(T + R - x, x - (X1 - 1 - T - R), 0)
            dy_ = max(T + R - y, y - (Y1 - 1 - T - R), 0)
            r2 = dx * dx + dy_ * dy_
            inside = T <= x < X1 - T and T <= y < Y1 - T and r2 <= R * R
            rim = T - 1 <= x <= X1 - T and T - 1 <= y <= Y1 - T and r2 <= (R + 1) ** 2
            if inside:
                continue
            c = (
                0xFF1B1D22
                if o == 0
                else (
                    0xFF14161A
                    if rim
                    else (
                        0xFFC4CAD3
                        if o == 1 and (x == 1 or y == 1)
                        else 0xFF3A3E46 if o == 1 else 0xFF7F8691 if x + y < X1 - x + Y1 - y else 0xFF5E646E
                    )
                )
            )
            d.fill(x, y, x + 1, y + 1, c)
    riv = [
        [0xFFF0B27A, 0xFFE09858, 0xFFB46A34],
        [0xFFE09858, 0xFFB46A34, 0xFF7A4020],
        [0xFFB46A34, 0xFF7A4020, 0xFF4E2812],
    ]
    for i in range(5):
        for px, py in (
            (4 + (X1 - 9) * i // 4, 4),
            (4 + (X1 - 9) * i // 4, Y1 - 5),
            (4, 4 + (Y1 - 9) * i // 4),
            (X1 - 5, 4 + (Y1 - 9) * i // 4),
        ):
            for r in range(3):
                for q in range(3):
                    d.fill(px - 1 + q, py - 1 + r, px + q, py + r, riv[r][q])
    out.append(
        (
            "U14",
            "Porthole",
            d.im,
            1,
            [
                ".porthole {",
                "  border: 7px solid #6E757F; /* lit #7F8691, shaded #5E646E */",
                "  border-radius: 6px; /* inside only */",
                "  outline: 1px solid #1B1D22;",
                "  box-shadow: inset 0 0 0 1px #14161A;",
                "}",
                "/* edge: light #C4CAD3 top left, dark #3A3E46 bottom right */",
                "/* rivets 3 x 3: #F0B27A #E09858 #B46A34 #7A4020 #4E2812 */",
                "/* rust, a few pixels: #8A5530 #6B3D22 */",
            ],
            "Frame of the 3D preview of the seas, instead of the ink frame F12.",
            "Iron, copper rivets. The middle stays empty: the sea shows.",
        )
    )
    # quill and page
    d = D(40, 26)
    d.fill(4, 22, 5, 23, 0xFF24160C)
    d.fill(5, 21, 6, 22, 0xFF4A3220)
    for i in range(12):
        d.fill(6 + i, 20 - i, 9 + min(i, 8), 21 - i, 0xFFB9AC92)
    out.append(
        (
            "U15",
            "Quill and turning page",
            d.im,
            2,
            [
                ".quill { filter: sepia(.4) brightness(.8); } /* Minecraft's feather */",
                ".quill .nib { background: #24160C; } /* 1 pixel, then #4A3220 */",
                f".turning-page {{ background: {css(a)}; opacity: .9 to .36;",
                "  border-left: 2px solid #7A5A3A;",
                "  box-shadow: -4px 0 #00000055; }",
            ],
            "The mouse in the book is the feather of Minecraft, tinted, with ink on its nib (the picture only shows the idea). When the chapter changes, a page crosses the right side.",
            "The nib is the exact point of the mouse, at the bottom left.",
        )
    )
    return out, icons, lock, pal


PALETTE = [
    ("Text", "INK"),
    ("Soft text", "INK_SOFT"),
    ("Too expensive", "INK_RED"),
    ("Affordable", "INK_GREEN"),
    ("Hearts", "INK_HEART"),
    ("Text on dark", "CREAM"),
    ("Gold", "GOLD"),
    ("Under the mouse", "LIT"),
]
# zones of the book, in pixels from its corner: name, x0, y0, x1, y1
ZONES = [
    ("1", "Chapter and level (U5)", 16, 20, 153, 33),
    ("2", "Search (U4)", 17, 35, 152, 46),
    ("3", "List (U4, U6)", 17, 49, 152, 183),
    ("4", "Name of the place (U5)", 169, 18, 299, 41),
    ("5", "Picture, or description (F1 to F13, U14)", 170, 42, 298, 159),
    ("6", "Buttons (U1 to U3)", 170, 163, 298, 179),
    ("7", "Spine", 158, 8, 162, 192),
]

# the same parts in HTML, for the page of the pack
DEMO = {
    "U1": "<button class=button>Button</button>",
    "U2": "<button class=button-main>Begin</button>",
    "U3": "<button class=button-locked>Locked</button>",
    "U4": '<div class=sheet style="height:28px"></div>',
    "U5": '<div class=band style="height:13px">Title</div>',
    "U6": '<div class=section>Section</div><div class=row>Line</div><div class="row chosen">Chosen</div>',
    "U7": "<div class=ribbon></div>",
    "U8": "<div class=slot></div>",
    "U9": "<div class=menu><div class=line>Line</div><div class=line>Line</div></div>",
}
