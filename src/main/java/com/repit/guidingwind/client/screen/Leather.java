package com.repit.guidingwind.client.screen;

import static com.repit.guidingwind.client.screen.Ink.*;

import com.repit.guidingwind.GuidingWind;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;

/** The wind and guide screens in the book's manner: its worn leather behind, strips of its paper as buttons. The widgets stay the game's own (Tab, narrator). */
public final class Leather {
    private static final ResourceLocation HIDE = GuidingWind.id("textures/gui/leather.png");
    private static final int GOLD = 0xFF8A6A34, GOLD_LIT = 0xFFE0B860;

    /** A piece of leather with a gilded line round it. */
    public static void panel(GuiGraphics g, int x0, int y0, int x1, int y1) {
        for (int y = y0; y < y1; y += 128)
            for (int x = x0; x < x1; x += 128)
                g.blit(HIDE, x, y, 0, 0, Math.min(128, x1 - x), Math.min(128, y1 - y), 128, 128);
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
            if (active) raised(g, x, y, x1 - 1, y1 - 1, lit ? shade(STRIP, 1.1f) : STRIP, lit);
            else {
                g.fill(x, y, x1 - 1, y1 - 1, 0xFF2A2019);
                g.fill(x + 1, y + 1, x1 - 2, y1 - 2, GREY);
            }
            label(
                    g,
                    getMessage(),
                    x + 3,
                    x1 - 3,
                    y + (getHeight() - 8) / 2,
                    active ? lit ? INK_RED : INK : 0xFFDCCFB8,
                    lit,
                    false);
        }
    }

    /** A slider: a groove in the leather, a brass knob. */
    public abstract static class Groove extends AbstractSliderButton {
        protected Groove(int x, int y, int width, int height, Component message, double value) {
            super(x, y, width, height, message, value);
        }

        @Override
        public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            int x = getX(),
                    y = getY(),
                    x1 = x + getWidth(),
                    y1 = y + getHeight(),
                    k = x + 1 + (int) (value * (getWidth() - 8));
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

    /**
     * An explanation on hover for every setting of a screen: a widget whose text comes from the key {@code k} gets the
     * tooltip {@code k.tip}, if the language has it and the widget has none yet. Called at the end of each settings screen's init.
     */
    public static void autoTips(List<? extends GuiEventListener> children) {
        for (var c : children) {
            if (!(c instanceof AbstractWidget w) || w.getTooltip() != null) continue;
            String k = key(w.getMessage());
            if (k != null && I18n.exists(k + ".tip")) w.setTooltip(Tooltip.create(Component.translatable(k + ".tip")));
        }
    }

    private static String key(Component c) {
        if (c.getContents() instanceof TranslatableContents t) return t.getKey();
        for (Component s : c.getSiblings()) {
            String k = key(s);
            if (k != null) return k;
        }
        return null;
    }

    /** Centred; too long, it slides while one is on it, and is cut otherwise. */
    private static void label(
            GuiGraphics g, Component text, int x0, int x1, int y, int color, boolean on, boolean shadow) {
        var font = Minecraft.getInstance().font;
        int w = font.width(text), room = x1 - x0;
        if (w <= room) {
            g.drawString(font, text, x0 + (room - w) / 2, y, color, shadow);
            return;
        }
        if (!on || !BookPage.moves()) {
            g.drawString(
                    font,
                    font.plainSubstrByWidth(text.getString(), room - font.width("\u2026")) + "\u2026",
                    x0,
                    y,
                    color,
                    shadow);
            return;
        }
        double go = (w - room) / 22.0, t = System.currentTimeMillis() / 1000.0 % (2 * go + 2);
        double at = t < 1 ? 0 : t < 1 + go ? (t - 1) / go : t < 2 + go ? 1 : 1 - (t - 2 - go) / go;
        g.enableScissor(x0, y - 2, x1, y + 10);
        g.drawString(font, text, x0 - (int) Math.round((w - room) * at), y, color, shadow);
        g.disableScissor();
    }

    private Leather() {}
}
