package com.repit.guidingwind.client.screen;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.FormattedCharSequence;

/** The book's inks, sizes and little drawing tools, shared by the book and its pages. */
final class Ink {
    static final int GAP = 2, HEADER_H = 14, FOOTER_H = 22, BTN_H = 16, BTN_PAD = 6, ROW_H = 24, HEAD_H = 16, UNLOCK_H = 31;
    /** Ink colours on parchment. */
    static final int INK = 0xFF2A180C, INK_SOFT = 0xFF4A3119, INK_RED = 0xFF751212, INK_GREEN = 0xFF1C400F, INK_HEART = 0xFF8C142A, RULE = 0x55482A12;

    /**
     * The book's mood: how much of the textures' red, green and blue is kept (1 = as drawn). Lower: browner and dimmer. Only the
     * paper and the cover are toned; text, icons and previews keep their own colours.
     */
    static final float[] PAPER = {0.81f, 0.77f, 0.71f}, COVER = {0.78f, 0.79f, 0.86f};

    /** A colour of the paper, or of the cover, toned like the texture. */
    static int tone(int color, float[] by) {
        return color & 0xFF000000 | (int) ((color >> 16 & 255) * by[0]) << 16 | (int) ((color >> 8 & 255) * by[1]) << 8 | (int) ((color & 255) * by[2]);
    }

    static final int WAX = 0xFF8B1A1A, WAX_HOVER = 0xFFB02222, WAX_RIM = 0xFF5E0E0E, GREY = 0xFF8A7A6A, GREY_RIM = 0xFF4E4236, CREAM = 0xFFF3D9C0;

    static void rule(GuiGraphics g, int x, int y, int w) {
        g.fill(x, y, x + w, y + 1, RULE);
    }

    /** Plain text of a laid-out line. */
    static String toText(FormattedCharSequence seq) {
        StringBuilder sb = new StringBuilder();
        seq.accept((i, st, cp) -> { sb.appendCodePoint(cp); return true; });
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
            "....##...."};
    private static final String[] STAR = {
            "....#....",
            "....#....",
            "...###...",
            "#########",
            ".#######.",
            "..#####..",
            "..#####..",
            ".##...##.",
            ".#.....#."};

    /** Pixel art, one letter per pixel. */
    static void pixels(GuiGraphics g, String[] art, int x, int y, int color) {
        for (int r = 0; r < art.length; r++) for (int c = 0; c < art[r].length(); c++)
            if (art[r].charAt(c) == '#') g.fill(x + c, y + r, x + c + 1, y + r + 1, color);
    }

    static void gear(GuiGraphics g, int x, int y, int color) {
        pixels(g, GEAR, x, y, color);
    }

    static void star(GuiGraphics g, int x, int y, int color) {
        pixels(g, STAR, x, y, color);
    }

    static void outline(GuiGraphics g, int x0, int y0, int x1, int y1, int color) {
        g.fill(x0, y0, x1, y0 + 1, color);
        g.fill(x0, y1 - 1, x1, y1, color);
        g.fill(x0, y0 + 1, x0 + 1, y1 - 1, color);
        g.fill(x1 - 1, y0 + 1, x1, y1 - 1, color);
    }

    private Ink() {}
}
