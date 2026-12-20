package com.repit.guidingwind.client.screen;

import java.util.Map;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.item.ItemStack;

/**
 * The ribbons slipped into the book, one per chapter: worn leather with the chapter's item on it, drawn like the game's own
 * textures (a few flat shades, light from the top left). One dye per family: places, living things, what is hidden, the sky.
 * Only what sticks out above the cover is ever seen.
 */
public final class Bookmark {
    /** Width, what sticks out at rest (the whole icon), and how much higher it goes. */
    static final int W = 18, REST = 18, RISE = 6;

    /** Shades of a dye: light, middle, grain, dark, outline. */
    private static final int[] PLACES = {0xFF87895A, 0xFF6C7048, 0xFF626640, 0xFF4E5233, 0xFF2C2F1D}, LIVING = {0xFFA3684F, 0xFF87503C, 0xFF7C4836, 0xFF63382A, 0xFF381E16},
            HIDDEN = {0xFF80677F, 0xFF665067, 0xFF5D485E, 0xFF4A394C, 0xFF29202B}, SKY = {0xFF6C8090, 0xFF536777, 0xFF4B5E6D, 0xFF3C4B58, 0xFF202A32},
            NETHER = {0xFF8E3A2E, 0xFF4A2A2C, 0xFF5C2E2C, 0xFF341C20, 0xFF180C0E},
            FADED = {0xFF85796A, 0xFF6E6457, 0xFF665C50, 0xFF524A40, 0xFF2E2923};
    private static final Map<String, int[]> DYES = Map.of("bestiary", LIVING, "divination", HIDDEN, "cave_map", HIDDEN, "astronomy", SKY, "aircraft", SKY, "nether", NETHER);

    /** The leather of the item in the hand: the same dye. */
    public static int dye(String chapter) {
        return DYES.getOrDefault(chapter, PLACES)[0];
    }

    /** The ribbon from {@code top} down to {@code bottom}, which the cover hides. */
    static void draw(GuiGraphics g, String chapter, ItemStack icon, int x, int top, int bottom, boolean faded) {
        int[] dye = faded ? FADED : DYES.getOrDefault(chapter, PLACES);
        g.fill(x + 1, top, x + W - 1, bottom, dye[4]); // the outline, its corners cut
        g.fill(x, top + 1, x + W, bottom, dye[4]);
        g.fill(x + 1, top + 1, x + W - 1, bottom, dye[1]);
        g.fill(x + W - 2, top + 2, x + W - 1, bottom, dye[3]);
        g.fill(x + 1, top + 1, x + W - 2, top + 2, dye[0]);
        g.fill(x + 1, top + 1, x + 2, bottom, dye[0]);
        for (int r = 2; r < bottom - top; r++) for (int c = 2; c < W - 2; c++) { // the grain of the leather
            int h = (r * 73856093 ^ c * 19349663 ^ chapter.length() * 83492791) >>> 7 & 15;
            if (h < 4) g.fill(x + c, top + r, x + c + 1, top + r + 1, dye[h == 0 ? 0 : 2]);
        }
        for (int c = 3; c < W - 3; c += 3) { // a seam under the icon, seen when the ribbon is up
            g.fill(x + c, top + REST + 1, x + c + 2, top + REST + 2, dye[0]);
            g.fill(x + c, top + REST + 2, x + c + 2, top + REST + 3, dye[3]);
        }
        g.renderItem(icon, x + 1, top + 2);
    }

    private Bookmark() {}
}
