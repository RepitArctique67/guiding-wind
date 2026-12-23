package com.repit.guidingwind.client;

/** Colours of the settings screens (winds, guides, particles), as 0xAARRGGBB. The colours of the book are in {@code screen/Ink}. */
public final class Palette {
    public static final int WHITE = 0xFFFFFFFF,
            /** Titles and labels. */
            TEXT = 0xFFE8DCC0,
            /** Explanations, less important than the labels. */
            HINT = 0xFFB8AC94,
            NOTE = 0xFFC8BCA0,
            /** What is chosen, or in use. */
            CHOSEN = 0xFFFFE08A,
            WARNING = 0xFFFFB080,
            /** Behind a 3D preview. */
            SCENE = 0xFF1A1410,
            /** Edge of a card, at rest and under the mouse. */
            CARD_EDGE = 0x60000000,
            CARD_EDGE_HOVER = 0xA0FFFFFF,
            /** Small square of a grid, at rest and under the mouse. */
            CELL = 0x40000000,
            CELL_HOVER = 0x60FFFFFF,
            /** The "?" of something that has no picture. */
            NO_PICTURE = 0xFF888888;

    private Palette() {}
}
