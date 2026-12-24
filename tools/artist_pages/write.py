"""Writes the wiki pages about what a player sees: "For artists" and "Interface and visual changes".

    ./gradlew artistPages
    python3 tools/artist_pages/write.py --note "What changed, in one sentence"

Needs Python 3.9 or later and Pillow (requirements.txt)."""

import hashlib
import io
import json
import os
import re
import sys
import time

from PIL import Image, ImageDraw

sys.dont_write_bytecode = True
import drawn_by_code as ui
from drawings import ALL, ASSETS, BOOK, FIGS, G, ITEMS, MOD, P, PARTS, UI, WIND, book, face, needle, png

DOCS = MOD / "docs/artists"
WIKI = MOD / "docs/docs/artists"
CHANGES = WIKI / "visual_changes.mdx"
PAGES = MOD / "docs/assets/guidingwind/artists"
STATE, LOG = DOCS / "state.json", DOCS / "changes.json"
REPO = "https://github.com/RepitArctique67/guiding-wind/blob/main/"

JAVA = "src/main/java/com/repit/guidingwind/client/"


def visible():
    """Everything a player sees: the client code, then textures, models, particles and shaders."""
    files = [f for f in (MOD / JAVA).rglob("*.java") if f.name != "package-info.java"] + [
        MOD / "branding/icon_1024.png"
    ]
    for d in ("textures", "models", "particles", "shaders"):
        files += [f for f in (ASSETS / d).rglob("*") if f.is_file() and not f.name.startswith(".")]
    return sorted((f.relative_to(MOD).as_posix(), f) for f in files)


def fingerprint():
    """Same sum in gradle/artist-pages.gradle: path then content."""
    d = hashlib.sha256()
    for rel, f in visible():
        d.update(rel.encode() + f.read_bytes())
    return d.hexdigest()


def state(files=None):
    """What is compared from one time to the next: each drawing, each file. Frames of one animation count as one."""
    sums = {}
    for rel, f in files or visible():
        sums.setdefault(re.sub(r"_?\d+(?=\.png$)", "", rel) if "/textures/" in rel else rel, hashlib.sha256()).update(
            f if isinstance(f, bytes) else f.read_bytes()
        )

    def one(im, extra=""):
        return hashlib.sha256(repr(im.size).encode() + im.tobytes() + extra.encode()).hexdigest()[:16]

    d = {r[0]: one(r[2]) for r in ITEMS + BOOK + FIGS + PARTS + WIND} | {r[0]: one(r[2], "\n".join(r[4])) for r in UI}
    d["L1"] = hashlib.sha256((MOD / "branding/icon_1024.png").read_bytes()).hexdigest()[:16]
    return {"drawings": d, "files": {k: v.hexdigest()[:16] for k, v in sorted(sums.items())}}


def compare(old, new):
    return {
        w: sorted(
            k
            for k in set(old) | set(new)
            if (w == "new" and k not in old)
            or (w == "removed" and k not in new)
            or (w == "changed" and k in old and k in new and old[k] != new[k])
        )
        for w in ("new", "changed", "removed")
    }


def make_changes():
    """Page "Interface and visual changes": adds today what differs from the last time. Called before the pictures are redone."""
    old, log, now = json.loads(STATE.read_text()), json.loads(LOG.read_text()) if LOG.exists() else [], state()
    note = sys.argv[sys.argv.index("--note") + 1] if "--note" in sys.argv else ""
    diff = {k: compare(old[k], now[k]) for k in ("drawings", "files")}
    if note or any(v for d in diff.values() for v in d.values()):
        day = time.strftime("%Y-%m-%d")
        if not log or log[0]["date"] != day:
            log.insert(0, {"date": day, "notes": [], "drawings": {}, "files": {}})
        e = log[0]
        if note and note not in e["notes"]:
            e["notes"].append(note)
        for kind, d in diff.items():
            for what, ids in d.items():
                for k in ids:
                    before = e[kind].get(k)
                    e[kind][k] = (
                        "new" if before == "new" and what == "changed" else "changed" if before == "removed" else what
                    )
                    if before == "new" and what == "removed":
                        del e[kind][k]
                    kept = PAGES / "before" / f"{day}_{k.lower()}.png"
                    if (
                        kind == "drawings"
                        and what != "new"
                        and before is None
                        and (PAGES / f"{k.lower()}.png").exists()
                    ):
                        put(kept, (PAGES / f"{k.lower()}.png").read_bytes())
    put(LOG, (json.dumps(log, indent=1, ensure_ascii=False) + "\n").encode())
    put(STATE, (json.dumps(now, indent=1) + "\n").encode())
    names, where = dict(ALL), {
        "I": "items",
        "P": "items",
        "B": "book",
        "U": "book_code",
        "F": "drawings",
        "W": "wind",
        "L": "wind",
    }
    t = [
        "What a player sees or clicks, and the code behind it: book, wind, guides, particles, textures. Newest first.",
        "Each file links to its history, with the exact lines changed.",
        "",
    ]
    for n, e in enumerate(log):
        t += [f"## {e['date']}", ""] + [f"{x}\n" for x in e["notes"]]
        if e["drawings"]:
            t += ["| Drawing | | Before | Now |", "|---|---|---|---|"]
            for k, what in sorted(e["drawings"].items(), key=lambda x: (x[0][0], int(x[0][1:]))):
                kept = f"before/{e['date']}_{k.lower()}"
                seen = n < 15 and (PAGES / f"{kept}.png").exists()
                t.append(
                    f"| [{k} {names.get(k, '')}]($artists/{where[k[0]]}) | {what} | "
                    + (f"![Before](@guidingwind:artists/{kept}){{width=140}}" if seen else "")
                    + " | "
                    + (f"![Now](@guidingwind:artists/{k.lower()}){{width=140}}" if n < 15 and k in names else "")
                    + " |"
                )
            t.append("")
        for title, code in (("Code", True), ("Files", False)):
            part = {k: v for k, v in e["files"].items() if k.endswith(".java") == code}
            if part:
                t += [f"### {title}", ""]
            for what in ("new", "changed", "removed"):
                l = [k for k in sorted(part) if part[k] == what]
                short = lambda k: k.replace(JAVA, "").replace("src/main/resources/assets/guidingwind/", "")
                link = lambda k: (
                    f"`{short(k)}`"
                    if what == "removed"
                    else f"[{short(k)}]({REPO.replace('blob', 'commits')}{k if (MOD / k).exists() else os.path.dirname(k)})"
                )
                if l:
                    t.append(f"- {what.capitalize()}: " + ", ".join(map(link, l)))
            if part:
                t.append("")
    for f in (PAGES / "before").glob("*.png"):
        if f.name[:10] not in [e["date"] for e in log[:15]]:
            f.unlink()
    put(
        CHANGES,
        (
            '---\n# Written by tools/artist_pages: do not edit.\ntitle: "Interface and visual changes"\nhide_meta: true\n---\n\n'
            + "\n".join(t).strip()
            + "\n"
        ).encode(),
    )


def put(path, data):
    if not path.exists() or path.read_bytes() != data:
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(data)


def make_wiki():
    """The section "For artists": text, one picture per drawing, CSS to copy."""
    make_changes()
    made = set()

    def out(path, data):
        put(path, data)
        made.add(path)

    def raw_png(im):
        o = io.BytesIO()
        im.save(o, "PNG", optimize=True)
        return o.getvalue()

    def pic(id_, name, im, scale, back=True):
        raw, w, _ = png(im, scale / 3, back)
        out(PAGES / f"{id_.lower()}.png", raw)
        return f"![{name}](@guidingwind:artists/{id_.lower()}){{width={round(w * 3)}}}"

    def file(f):
        """A link to the real file: in the game's textures, or a drawing the game does not hold as such."""
        if " to " in f:
            d = os.path.dirname(f)
            return f"[{f.replace(G, '')}]({REPO.replace('blob', 'tree')}src/main/resources/{d})"
        if f.startswith(P):
            return f"[{f[len(P):]}]({REPO}docs/artists/{f[len(P):]})"
        return (
            f"[{f.replace(G, '')}]({REPO}src/main/resources/{f})"
            if (ASSETS.parent.parent / f).exists()
            else f"`{f.replace(G, '')}`, to create"
        )

    def entry(id_, name, im, scale, f, size, use, keep, back=True):
        return (
            f"### {id_} {name}\n\n{pic(id_, name, im, scale, back)}\n\n{use}\n\n- File: {file(f)}, {size}\n- "
            + ("Free design." if keep == "Nothing." else f"Keep: {keep}")
            + "\n"
        )

    def wiki(name, title, text):
        out(
            WIKI / f"{name}.mdx",
            f'---\n# Written by tools/artist_pages: do not edit.\ntitle: "{title}"\nhide_meta: true\n---\n\n{text.strip()}\n'.encode(),
        )

    for r in WIND:
        out(DOCS / r[4][len(P) :], raw_png(r[2]))
    out(DOCS / "compass_face.png", raw_png(face))
    out(DOCS / "compass_needle.png", raw_png(needle))
    wiki(
        "start",
        "Start here",
        f"""
Guiding Wind is a pixel art mod. The player picks a place in an old travel book, and the wind shows the way. The mood is a traveller's notebook: worn leather, ink, brass, wind.

## Work to do

| Page | What it holds |
|---|---|
| [Items and particles]($artists/items) | {len(ITEMS)} items, {len(PARTS)} short animations |
| [The book]($artists/book) | {len(BOOK)} textures, the zones to respect, the colours |
| [Book parts drawn by the code]($artists/book_code) | {len(UI)} parts such as buttons and ribbons, with their CSS |
| [Ink drawings]($artists/drawings) | {len(FIGS)} drawings, one per chapter |
| [Wind and logo]($artists/wind) | {len(WIND)} wind lines, 1 logo |

Suggested order: items, book, ink drawings, particles, wind, logo. Take any part you like. What was redrawn lately: [Interface and visual changes]($artists/visual_changes).

## Files

- PNG with transparency. Keep the exact size and file name.
- Draw at real size. No resizing, no blur. The pictures here are enlarged: the link under each one opens the real file.
- The current textures are placeholders. Keep what "Keep" says, everything else is yours to change.

## See it in game

1. Make a resource pack for Minecraft 1.21.1 (`pack_format` 34) and turn it on.
2. Put your PNG in `{G}`, at the path given here.
3. Press F3 + T in game to reload.

The compass, the needle and the wind lines are not read by the game as they are: send them, we prepare the rest.

## Send

Send the PNG files, plus your layered file if you have one, and the name you want in the credits. Agree on rights and payment with Repit before you start.
""",
    )
    wiki(
        "items",
        "Items and particles",
        "## Items\n\nShown in the inventory and in the hand.\n\n"
        + "\n".join(entry(r[0], r[1], r[2], 8, *r[4:]) for r in ITEMS)
        + "\n## Particles\n\nEach strip shows the frames in order. In the game, one file per frame.\n\n"
        + "\n".join(entry(r[0], r[1], r[2], 4, *r[4:]) for r in PARTS),
    )

    im = book("gui/grimoire.png")
    c = im.split()
    im = Image.merge("RGBA", [b.point(lambda v, q=q: int(v * q)) for b, q in zip(c, ui.PAPER)] + [c[3]]).resize(
        (640, 400), Image.NEAREST
    )
    d = ImageDraw.Draw(im)
    for n, _, x0, y0, x1, y1 in ui.ZONES:
        d.rectangle((x0 * 2, y0 * 2, x1 * 2, y1 * 2), outline=(200, 20, 20, 255), width=2)
        d.rectangle((x0 * 2, y0 * 2, x0 * 2 + 16, y0 * 2 + 18), fill=(200, 20, 20, 255))
        d.text((x0 * 2 + 4, y0 * 2 + 1), n, fill="white", font_size=14)
    zones = pic("zones", "Zones of the book", im, 1)
    tone = lambda t: ui.css(0xFF000000 | sum(int(255 * q) << sh for q, sh in zip(t, (16, 8, 0))))
    wiki(
        "book",
        "The book",
        "## Textures\n\n"
        + "\n".join(entry(r[0], r[1], r[2], 2 if r[2].width > 100 else 4, *r[4:]) for r in BOOK)
        + f"""
## Zones

{zones}

Positions in pixels, from the top left corner of the 320 x 200 drawing. They are the same for B1, B2 and B3. Outside the zones, the drawing is free.

| Zone | What the game puts there | x | y | Size |
|---|---|---|---|---|
"""
        + "\n".join(
            f"| {n} | {t} | {x0} to {x1} | {y0} to {y1} | {x1 - x0} x {y1 - y0} |" for n, t, x0, y0, x1, y1 in ui.ZONES
        )
        + f"""

- The game darkens the file: pages multiplied by `{tone(ui.PAPER)}`, leather by `{tone(ui.COVER)}`. The picture above shows the result.
- The ribbons (U7) stand out by 18 pixels all round the book, slipped under the cover: keep its edge plain.

## Colours of the code

"""
        + pic("palette", "Colours", palette(), 1, False)
        + "\n\n| Use | Colour |\n|---|---|\n"
        + "\n".join(f"| {n} | `{ui.css(ui.C[k])}` |" for n, k in ui.PALETTE),
    )

    wiki(
        "book_code",
        "Book parts drawn by the code",
        "These parts have no file: the game draws them with flat rectangles. The CSS gives the same result, 1 px = 1 pixel of the game. To change one, send a drawing or new colours.\n\n"
        + "\n".join(
            f"## {i} {n}\n\n{pic(i, n, im, 3, False)}\n\n{use}\n\n- Keep: {keep}\n\n```{'text' if i == 'U13' else 'css'}\n"
            + "\n".join(c)
            + "\n```\n"
            for i, n, im, _, c, use, keep in UI
        )
        .replace('As PNG in "to draw/icons".', "")
        .replace("  \n", "\n"),
    )

    figs = []
    for i, n, im in FIGS:
        bg = Image.new("RGBA", im.size, (219, 199, 158, 255))
        bg.alpha_composite(im)
        figs.append(f"| {i} | {n} | {pic(i, n, bg, 2, False)} |")
    wiki(
        "drawings",
        "Ink drawings",
        f"""
All in one file: {file(G + "gui/grimoire_figures.png")}, 512 x 512, 4 columns of 128 x 128, in the order of the table. Keep each drawing in its own cell.

- Shown on the right page, behind the 3D preview and the text.
- Keep: thin ink lines, dark brown with a little red. The subject must be clear at once.
- F12 is the frame around the picture: 128 x 117, empty inside.
- The sheet is transparent. The background here is only for reading.

| | Chapter | Drawing |
|---|---|---|
"""
        + "\n".join(figs),
    )

    winds = []
    for i, n, im, _, f, size in WIND:
        bg = Image.new("RGBA", im.size, (92, 116, 140, 255))
        bg.alpha_composite(im)
        winds.append(f"### {i} {n}\n\n{pic(i, n, bg, 5, False)}\n\n- File: {file(f)}, {size}\n")
    logo = Image.open(MOD / "branding/icon_1024.png").convert("RGBA").resize((256, 256), Image.LANCZOS)
    wiki(
        "wind",
        "Wind and logo",
        "## Wind\n\nWhite lines that draw themselves, from left to right, then fade from the left.\n\n- Draw only the finished line, one file per path. We cut it into its 32 frames and make the fire version used in the Nether.\n- Keep: one line, 1 pixel wide, white, no gaps, from the left edge to the right.\n\n"
        + "\n".join(winds)
        + f"\n## Logo\n\n### L1 Logo\n\n{pic('L1', 'Logo', logo, 1, False)}\n\nMod pages and the in-game mod list.\n\n- File: [icon_1024.png]({REPO}branding/icon_1024.png), 1024 x 1024\n- Keep: readable at 64 x 64, in line with the compass I1.\n",
    )
    out(
        WIKI / "_meta.json",
        (
            json.dumps(
                {
                    "start.mdx": "Start here",
                    "visual_changes.mdx": "Interface and visual changes",
                    "items.mdx": "Items and particles",
                    "book.mdx": "The book",
                    "book_code.mdx": "Book parts drawn by the code",
                    "drawings.mdx": "Ink drawings",
                    "wind.mdx": "Wind and logo",
                },
                indent=2,
            )
            + "\n"
        ).encode(),
    )
    out(DOCS / "fingerprint.txt", (fingerprint() + "\n").encode())
    for folder in (DOCS, WIKI, PAGES):  # these three folders only hold what this function writes
        for f in folder.iterdir():
            if f not in made and f != CHANGES and f.suffix in (".png", ".mdx", ".pdf"):
                f.unlink()


def palette():
    im = Image.new("RGBA", (len(ui.PALETTE) * 60, 40))
    for i, (_, k) in enumerate(ui.PALETTE):
        im.paste(ui.Draw.c(ui.C[k]), (i * 60, 0, i * 60 + 60, 40))
    return im


if __name__ == "__main__":
    make_wiki()
    print("Wiki pages for artists: up to date")
