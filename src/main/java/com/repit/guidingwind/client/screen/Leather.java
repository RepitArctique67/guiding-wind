package com.repit.guidingwind.client.screen;

import static com.repit.guidingwind.client.screen.Ink.*;

import com.repit.guidingwind.GuidingWind;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/** The wind and guide screens in the book's manner: its worn leather behind, strips of its paper as buttons. The widgets stay the game's own (Tab, narrator). */
public final class Leather {
    private static final ResourceLocation HIDE = GuidingWind.id("textures/gui/leather.png");
    private static final int GOLD = 0xFF8A6A34, GOLD_LIT = 0xFFE0B860;

    /** A piece of leather with a gilded line round it. */
    public static void panel(GuiGraphics g, int x0, int y0, int x1, int y1) {
        for (int y = y0; y < y1; y += 128) for (int x = x0; x < x1; x += 128) g.blit(HIDE, x, y, 0, 0, Math.min(128, x1 - x), Math.min(128, y1 - y), 128, 128);
        outline(g, x0, y0, x1, y1, 0xFF160A06);
        outline(g, x0 + 2, y0 + 2, x1 - 2, y1 - 2, GOLD);
    }

    /** The button of {@link Button#builder}, on paper: {@code builder.build(Leather.Strip::new)}. */
    public static final class Strip extends Button {
        public Strip(Button.Builder builder) {
            super(builder);
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            int x = getX(), y = getY(), x1 = x + getWidth(), y1 = y + getHeight();
            boolean lit = active && isHoveredOrFocused();
            g.fill(x, y, x1, y1, isFocused() ? GOLD_LIT : 0xFF1C0F08);
            g.fill(x + 1, y + 1, x1 - 1, y1 - 1, active ? tone(lit ? 0xFFF2E0B4 : 0xFFD9C49A, PAPER) : 0xFF6E6252);
            g.fill(x + 1, y1 - 2, x1 - 1, y1 - 1, active ? tone(0xFFA88E62, PAPER) : 0xFF554A3C); // the strip has a thickness
            label(g, getMessage(), x + 3, x1 - 3, y + (getHeight() - 8) / 2, active ? lit ? INK_RED : INK : 0xFFB8AA94, lit, false);
        }
    }

    /** A slider: a groove in the leather, a brass knob. */
    public abstract static class Groove extends AbstractSliderButton {
        protected Groove(int x, int y, int width, int height, Component message, double value) {
            super(x, y, width, height, message, value);
        }

        @Override
        public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            int x = getX(), y = getY(), x1 = x + getWidth(), y1 = y + getHeight(), k = x + 1 + (int) (value * (getWidth() - 8));
            boolean lit = active && isHoveredOrFocused();
            g.fill(x, y, x1, y1, isFocused() ? GOLD_LIT : lit ? GOLD : 0xFF4A3020);
            g.fill(x + 1, y + 1, x1 - 1, y1 - 1, 0xFF1A0E08);
            g.fill(x + 1, y + 1, k, y1 - 1, 0xFF3A2416); // how far
            g.fill(k, y + 1, k + 6, y1 - 1, 0xFF3A2810);
            g.fill(k + 1, y + 2, k + 5, y1 - 2, lit ? GOLD_LIT : 0xFFB08A48);
            g.fill(k + 1, y + 2, k + 2, y1 - 2, 0xFFE6CC8C);
            label(g, getMessage(), x + 4, x1 - 4, y + (getHeight() - 8) / 2, active ? CREAM : 0xFF9A8C78, lit, true);
        }
    }

    /** Centred; too long, it slides while one is on it, and is cut otherwise. */
    private static void label(GuiGraphics g, Component text, int x0, int x1, int y, int color, boolean on, boolean shadow) {
        var font = Minecraft.getInstance().font;
        int w = font.width(text), room = x1 - x0;
        if (w <= room) { g.drawString(font, text, x0 + (room - w) / 2, y, color, shadow); return; }
        if (!on || !BookPage.moves()) { g.drawString(font, font.plainSubstrByWidth(text.getString(), room - font.width("\u2026")) + "\u2026", x0, y, color, shadow); return; }
        double go = (w - room) / 22.0, t = System.currentTimeMillis() / 1000.0 % (2 * go + 2);
        double at = t < 1 ? 0 : t < 1 + go ? (t - 1) / go : t < 2 + go ? 1 : 1 - (t - 2 - go) / go;
        g.enableScissor(x0, y - 2, x1, y + 10);
        g.drawString(font, text, x0 - (int) Math.round((w - room) * at), y, color, shadow);
        g.disableScissor();
    }

    private Leather() {}
}
