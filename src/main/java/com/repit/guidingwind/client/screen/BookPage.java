package com.repit.guidingwind.client.screen;

import static com.repit.guidingwind.client.screen.Ink.*;

import com.mojang.blaze3d.systems.RenderSystem;
import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.client.ClientConfig;
import com.repit.guidingwind.client.screen.CompassScreen.*;
import com.repit.guidingwind.network.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.*;
import net.minecraft.world.item.*;

/** One chapter of the book: its place on the paper, its content, what the mouse does there. */
abstract class BookPage {
    final CompassScreen book;
    final Category chapter;
    final Minecraft minecraft = Minecraft.getInstance();
    final Font font = minecraft.font;
    final OpenCompassPayload.Progress progress;
    /** Where the page is written, in screen pixels. */
    int listX, listY, listW, listH;

    BookPage(CompassScreen book, Category chapter) {
        this.book = book;
        this.chapter = chapter;
        this.progress = book.progress;
    }

    /** The book moved. */
    void place(int bx, int by) {
        listX = bx + 170;
        listY = by + 22;
        listW = 126;
        listH = CompassScreen.BH - 44;
    }

    /** The chapter was chosen. */
    void opened() {}

    /** Its content again, for what is searched (plain words, then mods). */
    void build(String q, List<String> modTokens) {}

    void layout() {}

    abstract void draw(GuiGraphics g, int mouseX, int mouseY);

    /** The dimension whose colours the paper takes; null: plain paper. */
    OpenCompassPayload.Dim mood() {
        return null;
    }

    /** The search filters lists only. */
    boolean searchable() {
        return true;
    }

    boolean clicked(double mx, double my, int button) {
        return false;
    }

    boolean dragged(double mx, double my, double dx, double dy) {
        return false;
    }

    void released() {}

    void scrolled(double mx, double my, double sy) {}

    /** Something is being written on the page itself: every key goes there. */
    boolean writing() {
        return false;
    }

    void typed(char c) {}

    /** A key nobody else wanted. */
    boolean key(int key) {
        return false;
    }

    private static final ResourceLocation FIGURES = GuidingWind.id("textures/gui/grimoire_figures.png");
    private static final List<String> DRAWN = List.of(
            "structures",
            "biomes",
            "groups",
            "missions",
            "bestiary",
            "atlas",
            "divination",
            "cave_map",
            "astronomy",
            "aircraft");
    private static final int NETHER = 12; // its own cell, after the frame
    static final int FRAME_W = 128, FRAME_H = 117;

    /** The chapter's own drawing (tools/GrimoireArt.java), 128 x 128: pale ink on the paper, behind everything. */
    final void figure(GuiGraphics graphics, String key, int x, int y, float ink) {
        int i = DRAWN.indexOf(key);
        // a chapter added by another mod: the wind
        picture(graphics, x, y, key.equals("nether") ? NETHER : i < 0 ? DRAWN.size() : i, 128, ink);
    }

    /** The frame around the view, drawn by hand. */
    final void frame(GuiGraphics g, int x, int y) {
        picture(g, x, y, 11, FRAME_H, 1);
    }

    private static void picture(GuiGraphics graphics, int x, int y, int cell, int h, float ink) {
        RenderSystem.enableBlend();
        graphics.setColor(1, 1, 1, ink);
        graphics.blit(FIGURES, x, y, cell % 4 * 128, cell / 4 * 128, 128, h, 512, 512);
        graphics.setColor(1, 1, 1, 1);
    }

    static boolean moves() {
        return ClientConfig.BOOK_MOTION.get();
    }

    /** A text too long for its place: cut, or (the line one is on) sliding gently to its end and back. */
    final void slide(GuiGraphics graphics, String text, int x, int y, int room, int color, boolean on) {
        int over = font.width(text) - room;
        if (over <= 0 || !on || !moves()) {
            graphics.drawString(font, fit(text, room), x, y, color, false);
            return;
        }
        // 22 pixels a second, a rest at each end
        double go = over / 22.0, time = System.currentTimeMillis() / 1000.0 % (2 * go + 2.4);
        double at =
                time < 1.2 ? 0 : time < 1.2 + go ? (time - 1.2) / go : time < 2.4 + go ? 1 : 1 - (time - 2.4 - go) / go;
        graphics.enableScissor(x, y - 1, x + room, y + 10);
        graphics.pose().pushPose();
        graphics.pose().translate(-over * at, 0, 0);
        graphics.drawString(font, text, x, y, color, false);
        graphics.pose().popPose();
        graphics.disableScissor();
    }

    final boolean inList(double mx, double my) {
        return mx >= listX && mx < listX + listW && my >= listY && my < listY + listH;
    }

    final void refresh() {
        book.refresh();
    }

    final boolean canPay(int cost) {
        return book.canPay(cost);
    }

    final String fit(String s, int w) {
        return book.fit(s, w);
    }

    final String fit(Component c, int w) {
        return book.fit(c, w);
    }

    final Price price(int cost) {
        return book.price(cost);
    }

    final int buttonW(String label, Style s) {
        return book.buttonW(label, s);
    }

    final int button(GuiGraphics g, int x, int y, String label, Style s, int mouseX, int mouseY, Runnable action) {
        return book.button(g, x, y, label, s, mouseX, mouseY, action);
    }

    /** Top of a right-hand sub-page: optional back link, the title, a rule; returns where the body starts. */
    int pageHeader(GuiGraphics graphics, String back, Runnable onBack, Component title, int mouseX, int mouseY) {
        int y = listY;
        if (back != null) {
            button(graphics, listX, y + 1, back, Style.LINK, mouseX, mouseY, onBack);
            y += 12;
        }
        graphics.drawString(font, fit(title, listW), listX, y + 1, INK, false);
        rule(graphics, listX, y + 11, listW);
        return y + HEADER_H;
    }

    /** Bottom of a right-hand page: a soft hint on the left, the action button on the right (centred when alone); both always fit. */
    int footerTop() {
        return listY + listH - FOOTER_H;
    }

    void pageFooter(
            GuiGraphics graphics, String hint, String label, Style st, Runnable action, int mouseX, int mouseY) {
        int y = footerTop() + (FOOTER_H - BTN_H) / 2, bw = 0;
        if (label != null) {
            String l = fit(label, listW - 2 * BTN_PAD);
            bw = buttonW(l, st);
            button(
                    graphics,
                    hint == null ? listX + (listW - bw) / 2 : listX + listW - bw,
                    y,
                    l,
                    st,
                    mouseX,
                    mouseY,
                    action);
        }
        if (hint == null) return;
        if (bw > 0) {
            graphics.drawString(font, fit(hint, listW - bw - 2 * GAP), listX, y + 4, INK_SOFT, false);
            return;
        }
        var lines = font.split(Component.literal(hint), listW);
        for (int i = 0; i < Math.min(2, lines.size()); i++)
            graphics.drawString(font, lines.get(i), listX, footerTop() + 2 + i * 10, INK_SOFT, false);
    }
}
