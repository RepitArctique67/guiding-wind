package com.repit.guidingwind.client.screen;

import static com.repit.guidingwind.client.screen.Ink.*;

import com.repit.guidingwind.client.screen.CompassScreen.*;
import com.repit.guidingwind.network.*;
import com.repit.guidingwind.target.CompassTarget;
import java.util.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.*;
import net.minecraft.world.item.*;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.network.PacketDistributor;

/** One chapter of the book: its place on the paper, its content, what the mouse does there. */
abstract class BookPage {
    final CompassScreen book;
    final Category chapter;
    final net.minecraft.client.Minecraft minecraft = net.minecraft.client.Minecraft.getInstance();
    final net.minecraft.client.gui.Font font = minecraft.font;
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

    /** A key nobody else wanted. */
    boolean key(int key) {
        return false;
    }

    /** Until a chapter has its own left page (the list is still on the right): what it is for, and the gear. */
    final void drawAbout(GuiGraphics g, int mouseX, int mouseY) {
        int x = listX - 150, y = listY + 36;
        var lines = font.split(Component.translatable("screen.guidingwind.about." + chapter.key()), 128);
        for (int i = 0; i < lines.size(); i++) g.drawString(font, lines.get(i), x, y + i * 11, INK_SOFT, false);
        book.gearButton(g, x + 112, listY + 138, mouseX, mouseY);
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
    int pageHeader(GuiGraphics g, String back, Runnable onBack, Component title, int mouseX, int mouseY) {
        int y = listY;
        if (back != null) {
            button(g, listX, y + 1, back, Style.LINK, mouseX, mouseY, onBack);
            y += 12;
        }
        g.drawString(font, fit(title, listW), listX, y + 1, INK, false);
        rule(g, listX, y + 11, listW);
        return y + HEADER_H;
    }

    /** Bottom of a right-hand page: a soft hint on the left, the action button on the right (centred when alone); both always fit. */
    int footerTop() {
        return listY + listH - FOOTER_H;
    }

    void pageFooter(GuiGraphics g, String hint, String label, Style st, Runnable action, int mouseX, int mouseY) {
        int y = footerTop() + (FOOTER_H - BTN_H) / 2, bw = 0;
        if (label != null) {
            String l = fit(label, listW - 2 * BTN_PAD);
            bw = buttonW(l, st);
            button(g, hint == null ? listX + (listW - bw) / 2 : listX + listW - bw, y, l, st, mouseX, mouseY, action);
        }
        if (hint == null) return;
        if (bw > 0) { g.drawString(font, fit(hint, listW - bw - 2 * GAP), listX, y + 4, INK_SOFT, false); return; }
        var lines = font.split(Component.literal(hint), listW);
        for (int i = 0; i < Math.min(2, lines.size()); i++) g.drawString(font, lines.get(i), listX, footerTop() + 2 + i * 10, INK_SOFT, false);
    }
}
