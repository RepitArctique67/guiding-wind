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
    private static final int[] PLACES = {0xFF87895A, 0xFF6C7048, 0xFF626640, 0xFF4E5233, 0xFF2C2F1D},
            LIVING = {0xFFA3684F, 0xFF87503C, 0xFF7C4836, 0xFF63382A, 0xFF381E16},
            HIDDEN = {0xFF80677F, 0xFF665067, 0xFF5D485E, 0xFF4A394C, 0xFF29202B},
            SKY = {0xFF6C8090, 0xFF536777, 0xFF4B5E6D, 0xFF3C4B58, 0xFF202A32},
            NETHER = {0xFF8E3A2E, 0xFF4A2A2C, 0xFF5C2E2C, 0xFF341C20, 0xFF180C0E},
            FADED = {0xFF85796A, 0xFF6E6457, 0xFF665C50, 0xFF524A40, 0xFF2E2923};
    /** The edge of the book a ribbon sticks out of. */
    enum Edge {
        TOP,
        LEFT,
        RIGHT,
        BOTTOM
    }

    private static final int[] SETTINGS = {0xFF9C7A52, 0xFF7E5E3C, 0xFF745636, 0xFF5C4228, 0xFF2E2014};
    private static final Map<String, int[]> DYES = Map.of(
            "settings",
            SETTINGS,
            "bestiary",
            LIVING,
            "divination",
            HIDDEN,
            "cave_map",
            HIDDEN,
            "astronomy",
            SKY,
            "aircraft",
            SKY,
            "nether",
            NETHER);

    /** The leather of the item in the hand: the same dye. */
    public static int dye(String chapter) {
        return DYES.getOrDefault(chapter, PLACES)[0];
    }

    /**
     * The ribbon, from its tip to where the cover hides it ({@code len} long), on any edge. {@code x, y}: the corner of its
     * tip on the side where its width starts (left for a ribbon at the top or bottom, top for one at a side).
     */
    static void draw(
            GuiGraphics graphics, String chapter, ItemStack icon, Edge edge, int x, int y, int len, boolean faded) {
        int[] dye = faded ? FADED : DYES.getOrDefault(chapter, PLACES);
        Strip strip = new Strip(graphics, edge, x, y);
        Ink.together(graphics, () -> {
            strip.fill(0, 1, len, W - 1, dye[4]); // the outline, its corners cut
            strip.fill(1, 0, len, W, dye[4]);
            strip.fill(1, 1, len, W - 1, dye[1]);
            strip.fill(2, W - 2, len, W - 1, dye[3]);
            strip.fill(1, 1, 2, W - 2, dye[0]);
            strip.fill(1, 1, len, 2, dye[0]);
            // the grain of the leather
            for (int r = 2; r < len; r++)
                for (int c = 2; c < W - 2; c++) {
                    int h = (r * 73856093 ^ c * 19349663 ^ chapter.length() * 83492791) >>> 7 & 15;
                    if (h < 4) strip.fill(r, c, r + 1, c + 1, dye[h == 0 ? 0 : 2]);
                }
            for (int c = 3; c < W - 3; c += 3) { // a seam under the icon, seen when the ribbon is up
                strip.fill(REST + 1, c, REST + 2, c + 2, dye[0]);
                strip.fill(REST + 2, c, REST + 3, c + 2, dye[3]);
            }
        });
        int[] at = strip.corner(2, 1, 18, 17); // the icon always upright, at the tip
        if (icon.isEmpty() && chapter.equals("settings")) Ink.gear(graphics, at[0] + 4, at[1] + 4, 0xFFE8D6A8);
        else graphics.renderItem(icon, at[0], at[1]);
    }

    /** Along the ribbon (u, from its tip) and across it (v) to the screen. */
    private record Strip(GuiGraphics g, Edge edge, int x, int y) {
        int[] corner(int u0, int v0, int u1, int v1) {
            return switch (edge) {
                case TOP -> new int[] {x + v0, y + u0};
                case BOTTOM -> new int[] {x + v0, y - u1};
                case LEFT -> new int[] {x + u0, y + v0};
                case RIGHT -> new int[] {x - u1, y + v0};
            };
        }

        void fill(int u0, int v0, int u1, int v1, int color) {
            int[] a = corner(u0, v0, u1, v1);
            boolean across = edge == Edge.TOP || edge == Edge.BOTTOM;
            g.fill(a[0], a[1], a[0] + (across ? v1 - v0 : u1 - u0), a[1] + (across ? u1 - u0 : v1 - v0), color);
        }
    }

    private Bookmark() {}
}
