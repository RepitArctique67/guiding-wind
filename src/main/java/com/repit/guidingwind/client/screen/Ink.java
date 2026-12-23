package com.repit.guidingwind.client.screen;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.FormattedCharSequence;

/** The book's inks, sizes and little drawing tools, shared by the book and its pages. */
final class Ink {
    static final int GAP = 2,
            HEADER_H = 14,
            FOOTER_H = 22,
            BTN_H = 16,
            BTN_PAD = 6,
            ROW_H = 24,
            HEAD_H = 16,
            UNLOCK_H = 31;
    /** Ink colours on parchment. */
    static final int INK = 0xFF2A180C,
            INK_SOFT = 0xFF4A3119,
            INK_RED = 0xFF6A0E0E,
            INK_GREEN = 0xFF1C400F,
            INK_HEART = 0xFF760E22,
            RULE = 0x55482A12;

    /**
     * The book's mood: how much of the textures' red, green and blue is kept (1 = as drawn). Lower: browner and dimmer. Only the
     * paper and the cover are toned; text, icons and previews keep their own colours.
     */
    static final float[] PAPER = {0.68f, 0.64f, 0.575f}, COVER = {0.78f, 0.79f, 0.86f};

    /** A colour of the paper, or of the cover, toned like the texture. */
    static int tone(int color, float[] by) {
        return color & 0xFF000000
                | (int) ((color >> 16 & 255) * by[0]) << 16
                | (int) ((color >> 8 & 255) * by[1]) << 8
                | (int) ((color & 255) * by[2]);
    }

    static final int GREY = 0xFF64584A, CREAM = 0xFFF3D9C0, GOLD = 0xFFE8C270;

    /*
     * What makes the parts of the book tell apart (text 4.5:1 at least, edges 3:1):
     *   the page is the darkest paper, nothing to read on it;
     *   what is read lies on light sheets, sunk into the page: the list, the view, the search;
     *   names are in light ink on a dark band;
     *   what can be clicked is raised, with a lit edge and a shadow; gold when the mouse is on it;
     *   the line chosen is in negative: light on dark.
     */
    static final int BAND = 0xF22E1A10,
            BAND_SOFT = 0xFFD2B68C,
            BAND_GREEN = 0xFFA8D27A,
            BAND_RED = 0xFFFF9C86,
            BAND_HEART = 0xFFFFA9B4;
    /** The buttons, close to the paper so that nothing glares: plain ones, the red one, and the gold line under the mouse. */
    static final int STRIP = 0xFFB89D70, WAX = 0xFF821919, WAX_HOVER = 0xFF9C2222, LIT = 0xFFD6AE5C;

    static final int BUTTON_TEXT_OFF = 0xFFDCCFB8;
    /** The list: title of a section, line under it, line under the mouse, star of a favourite. */
    static final int SECTION = 0x50482A12,
            SECTION_HOVER = 0x70482A12,
            SECTION_LINE = 0x99603C1E,
            ROW_HOVER = 0x50FFF3CE,
            STAR_GOLD = 0xFFE0B020;
    /** Scroll bars and sliders: a brass knob in its groove. */
    static final int SCROLL_GROOVE = 0x66301C0E, KNOB = 0xFFB08A48, KNOB_LIT = 0xFFE6CC8C;
    /** A place to write on a poster, at rest and while writing. */
    static final int FIELD = 0x22603C1E, FIELD_EDITED = 0x40FFF3CE;
    /** Small menus over the book. */
    static final int MENU = 0xFFE2CE9E, MENU_HOVER = 0x33603C1E, SHADOW = 0x55000000;

    private static final int SHEET = 0x4DF2DFB4;
    /** How much lighter a button's edge is at the top and at the left, how much darker at the bottom and at the right. */
    private static final float TOP = 1.20f, LEFT = 1.10f, BOTTOM = 0.74f, RIGHT = 0.84f;

    private static boolean together;

    /**
     * Sends all the {@code g.fill} of a drawing to the graphics card at once; alone, each one is a trip of its own, and that is
     * most of what the book costs. Only for fills: an image or an item inside would come out under them.
     */
    static void together(GuiGraphics graphics, Runnable fills) {
        if (together) {
            fills.run();
            return;
        }
        together = true;
        try {
            graphics.drawManaged(fills);
        } finally {
            together = false;
        }
    }

    /** A name's band. */
    static void band(GuiGraphics graphics, int x0, int y0, int x1, int y1) {
        together(graphics, () -> {
            graphics.fill(x0, y0, x1, y1, BAND);
            graphics.fill(x0, y1 - 1, x1, y1, 0xFF8A6A34);
        });
    }

    /** A light sheet sunk into the page. */
    static void sheet(GuiGraphics graphics, int x0, int y0, int x1, int y1) {
        together(graphics, () -> {
            graphics.fill(x0, y0, x1, y1, SHEET);
            outline(graphics, x0 - 1, y0 - 1, x1 + 1, y1 + 1, 0xFF3A2414);
            graphics.fill(x0, y0, x1, y0 + 1, 0x59301C0E);
            graphics.fill(x0, y0 + 1, x0 + 1, y1, 0x40301C0E);
        });
    }

    /** Something to click: it stands out of the page. */
    static void raised(GuiGraphics graphics, int x0, int y0, int x1, int y1, int face, boolean lit) {
        together(graphics, () -> {
            graphics.fill(x0 + 1, y1, x1 + 1, y1 + 1, 0x70000000); // its shadow
            graphics.fill(x1, y0 + 1, x1 + 1, y1, 0x70000000);
            outline(graphics, x0, y0, x1, y1, lit ? LIT : 0xFF24130A);
            graphics.fill(x0 + 1, y0 + 1, x1 - 1, y1 - 1, face);
            graphics.fill(x0 + 1, y0 + 1, x1 - 1, y0 + 2, shade(face, TOP));
            graphics.fill(x0 + 1, y0 + 2, x0 + 2, y1 - 1, shade(face, LEFT));
            graphics.fill(x0 + 2, y1 - 2, x1 - 1, y1 - 1, shade(face, BOTTOM));
            graphics.fill(x1 - 2, y0 + 2, x1 - 1, y1 - 2, shade(face, RIGHT));
        });
    }

    static int shade(int c, float k) {
        return c & 0xFF000000
                | Math.min(255, (int) ((c >> 16 & 255) * k)) << 16
                | Math.min(255, (int) ((c >> 8 & 255) * k)) << 8
                | Math.min(255, (int) ((c & 255) * k));
    }

    static void rule(GuiGraphics g, int x, int y, int w) {
        g.fill(x, y, x + w, y + 1, RULE);
    }

    /** Plain text of a laid-out line. */
    static String toText(FormattedCharSequence seq) {
        StringBuilder sb = new StringBuilder();
        seq.accept((i, st, cp) -> {
            sb.appendCodePoint(cp);
            return true;
        });
        return sb.toString();
    }

    /** Too expensive, said by a shape too and not only by the red ink. */
    static final String CROSS = "\u2717 ";
    /** The same in width and in height: a true circle, and so is its hole. */
    private static final String[] GEAR = {
        "....##....",
        ".##.##.##.",
        ".########.",
        "..##..##..",
        "###....###",
        "###....###",
        "..##..##..",
        ".########.",
        ".##.##.##.",
        "....##...."
    };

    private static final String[] STAR = {
        "....#....",
        "....#....",
        "...###...",
        "#########",
        ".#######.",
        "..#####..",
        "..#####..",
        ".##...##.",
        ".#.....#."
    };

    /** Pixel art, one letter per pixel. */
    static void pixels(GuiGraphics graphics, String[] art, int x, int y, int color) {
        together(graphics, () -> {
            for (int r = 0; r < art.length; r++)
                for (int c = 0; c < art[r].length(); c++)
                    if (art[r].charAt(c) == '#') graphics.fill(x + c, y + r, x + c + 1, y + r + 1, color);
        });
    }

    static void gear(GuiGraphics g, int x, int y, int color) {
        pixels(g, GEAR, x, y, color);
    }

    static void star(GuiGraphics g, int x, int y, int color) {
        pixels(g, STAR, x, y, color);
    }

    static void outline(GuiGraphics graphics, int x0, int y0, int x1, int y1, int color) {
        together(graphics, () -> {
            graphics.fill(x0, y0, x1, y0 + 1, color);
            graphics.fill(x0, y1 - 1, x1, y1, color);
            graphics.fill(x0, y0 + 1, x0 + 1, y1 - 1, color);
            graphics.fill(x1 - 1, y0 + 1, x1, y1 - 1, color);
        });
    }

    private Ink() {}
}
