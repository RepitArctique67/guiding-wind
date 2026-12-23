package com.repit.guidingwind.client.screen;

import static com.repit.guidingwind.client.screen.Ink.*;

import com.repit.guidingwind.client.Favorites;
import com.repit.guidingwind.client.screen.CompassScreen.*;
import com.repit.guidingwind.network.*;
import com.repit.guidingwind.target.CompassTarget;
import java.util.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.*;
import net.minecraft.world.item.*;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/** A page that is a list of rows: headings that fold, entries, routes; scrolled and clicked the same way everywhere. */
abstract class ListPage extends BookPage {
    ListPage(CompassScreen book, Category chapter) {
        super(book, chapter);
    }

    enum Kind {
        HEADER,
        ENTRY,
        ACTION,
        MISSION,
        UNLOCK
    }

    /** The row reached with the arrows or the mouse, -1: none. */
    int cursor = -1;
    /** It was reached with the arrows: it is shown; the mouse shows its own line. */
    private boolean keyed;

    record Row(
            Kind kind,
            CompassTarget target,
            int cost,
            Component title,
            String subtitle,
            ItemStack icon,
            String haystack,
            Runnable action,
            String ns,
            String missionKey,
            int route) {
        Row {
            if (kind != Kind.HEADER && title.getString().isBlank())
                title = Component.translatable("screen.guidingwind.unnamed"); // a mark or a quest nobody named
        }

        int height() {
            return kind == Kind.HEADER ? HEAD_H : kind == Kind.UNLOCK ? UNLOCK_H : ROW_H;
        }
    }

    final List<Row> shown = new ArrayList<>();

    int[] tops = new int[0];

    int contentH;

    double scroll;

    boolean draggingBar;

    int maxScroll() {
        return Math.max(0, contentH - listH);
    }

    void drawList(GuiGraphics graphics, int mouseX, int mouseY) {
        int before = book.hits.size();
        sheet(graphics, listX - 3, listY - 1, listX + listW + 6, listY + listH + 1);
        graphics.enableScissor(listX - 3, listY, listX + listW, listY + listH);
        for (int i = 0; i < shown.size(); i++) {
            int ry = listY + tops[i] - (int) scroll;
            Row row = shown.get(i);
            if (ry + height(row) < listY) continue;
            if (ry > listY + listH) break;
            if (i == cursor && keyed) graphics.fill(listX, ry, listX + listW, ry + height(row) - 1, 0x3A603C1E);
            boolean hover = !book.menuOpen()
                    && mouseX >= listX
                    && mouseX < listX + listW
                    && mouseY >= Math.max(ry, listY)
                    && mouseY < Math.min(ry + height(row), listY + listH);
            switch (row.kind) {
                case HEADER -> drawHeader(graphics, row, ry, hover);
                case UNLOCK -> drawUnlock(graphics, row, ry, mouseX, mouseY);
                default -> drawEntry(graphics, row, ry, hover);
            }
        }
        // The buttons of a line that is partly hidden cannot be clicked.
        for (int i = book.hits.size() - 1; i >= before; i--)
            if (book.hits.get(i).y0() < listY - 3 || book.hits.get(i).y1() > listY + listH + 3) book.hits.remove(i);
        if (shown.isEmpty()) {
            var lines = font.split(Component.translatable(emptyKey()), listW - 8);
            for (int i = 0; i < lines.size(); i++)
                graphics.drawString(font, lines.get(i), listX + 4, listY + 20 + i * 10, INK_SOFT, false);
        }
        graphics.disableScissor();
        if (maxScroll() > 0) { // a thin ink thread with a knob
            int sx = listX + listW + 3;
            graphics.fill(sx - 2, listY, sx + 3, listY + listH, SCROLL_GROOVE);
            int kh = Math.max(10, (int) (listH * (listH / (float) contentH)));
            int ky = listY + (int) ((listH - kh) * (scroll / maxScroll()));
            graphics.fill(sx - 2, ky, sx + 3, ky + kh, 0xFF24130A); // a brass knob in its groove
            graphics.fill(sx - 1, ky + 1, sx + 2, ky + kh - 1, draggingBar ? GOLD : KNOB);
            graphics.fill(sx - 1, ky + 1, sx, ky + kh - 1, KNOB_LIT);
        }
    }

    void drawEntry(GuiGraphics graphics, Row row, int ry, boolean hover) {
        int lockedTier = lockedTier(row);
        if (hover && lockedTier == 0) graphics.fill(listX, ry, listX + listW, ry + ROW_H - 1, FIELD);
        graphics.renderItem(row.icon, listX + 1, ry + 3);
        if (row.kind == Kind.ENTRY && row.target != null && Favorites.has(row.target)) {
            graphics.pose().pushPose();
            graphics.pose().translate(0, 0, 200); // above the item icon
            graphics.drawString(font, "\u2605", listX + 11, ry + 12, STAR_GOLD, true);
            graphics.pose().popPose();
        }
        String price = lockedTier > 0
                ? Component.translatable("screen.guidingwind.tier.short", lockedTier)
                        .getString()
                : row.cost > 0 ? price(row.cost).text() : "";
        int titleW = listW - 22 - (price.isEmpty() ? 0 : font.width(price) + 4);
        boolean on = hover || row == lit();
        int ink = negative(row) ? CREAM : lockedTier > 0 ? INK_SOFT : INK, soft = negative(row) ? BAND_SOFT : INK_SOFT;
        slide(graphics, row.title.getString(), listX + 20, ry + 3, titleW, ink, on);
        slide(graphics, row.subtitle, listX + 20, ry + 13, listW - 22, soft, on);
        if (hover && (font.width(row.title) > titleW || font.width(row.subtitle) > listW - 22))
            book.tooltip(List.of(row.title, Component.literal(row.subtitle)));
        if (!price.isEmpty())
            graphics.drawString(
                    font,
                    price,
                    listX + listW - font.width(price),
                    ry + 3,
                    lockedTier > 0 ? INK_SOFT : canPay(row.cost) ? INK_GREEN : INK_RED,
                    false);
        // faded ink: not yet in the grimoire
        if (lockedTier > 0) graphics.fill(listX, ry, listX + listW, ry + ROW_H - 1, 0x33E9D9B5);
        rule(graphics, listX + 4, ry + ROW_H - 1, listW - 8);
    }

    /** "Unlock tier N": emerald icon, the price (green if affordable) or "by quests". */
    void drawUnlock(GuiGraphics graphics, Row row, int ry, int mouseX, int mouseY) {
        boolean can = canUnlock(row);
        int y = ry + 2;
        book.button(
                graphics,
                listX,
                y,
                listW,
                fit(row.title, listW - 6),
                can ? Style.WAX : Style.LOCKED,
                mouseX,
                mouseY,
                can ? () -> PacketDistributor.sendToServer(new UnlockTierPayload(row.route)) : null);
        String price = (can || progress.tierMode() == 1 ? "" : CROSS) + row.subtitle;
        graphics.drawString(
                font,
                fit(price, listW),
                listX + Math.max(0, listW - font.width(price)) / 2,
                ry + 19,
                can ? INK_SOFT : INK_RED,
                false);
        if (inList(mouseX, mouseY) && mouseY >= ry && mouseY < ry + UNLOCK_H)
            book.tooltip(List.of(row.title, Component.literal(row.subtitle), Component.literal(row.haystack)));
        graphics.fill(listX, ry + UNLOCK_H - 2, listX + listW, ry + UNLOCK_H - 1, SECTION_LINE);
    }

    /** The tier this row needs if it is still locked for the player, else 0. */
    int lockedTier(Row row) {
        if (!progress.tiersEnabled()) return 0;
        int tier, chapter;
        if (row.kind == Kind.ENTRY && row.target != null) {
            tier = book.tierOf.getOrDefault(row.target, 1);
            chapter = row.target.kind().isTag() ? 2 : row.target.kind().isBiome() ? 1 : 0;
        } else if (row.kind == Kind.MISSION
                && row.missionKey != null
                && row.missionKey.startsWith(CompassScreen.BEAST_KEY)) {
            tier = book.beastTier.getOrDefault(row.missionKey, 0);
            chapter = 3;
        } else return 0;
        return tier > progress.tier(chapter) ? tier : 0;
    }

    boolean canUnlock(Row row) {
        if (progress.tierMode() == 1) return false; // quests only
        var p = minecraft.player;
        // creative pays too (tiers are tested by hand)
        return p == null || p.getInventory().countItem(Items.EMERALD) >= row.cost;
    }

    /** Mod section heading: illuminated initial, name, number of entries, fold mark. */
    void drawHeader(GuiGraphics graphics, Row row, int ry, boolean hover) {
        boolean closed = row.route == 1;
        hover |= keyed && cursor >= 0 && cursor < shown.size() && shown.get(cursor) == row; // reached with the arrows
        // to be opened: it looks like it
        if (closed) raised(graphics, listX - 1, ry, listX + listW - 1, ry + HEAD_H - 2, STRIP, hover);
        else graphics.fill(listX - 2, ry, listX + listW, ry + HEAD_H - 2, hover ? SECTION_HOVER : SECTION);
        String mark = row.route == 1 ? "▸" : "▾";
        graphics.drawString(font, mark, listX + 2, ry + 3, INK_RED, false);
        int nameW = listW - 20 - font.width(row.subtitle) - 6;
        slide(graphics, row.title.getString(), listX + 11, ry + 3, nameW, hover ? INK_RED : INK, hover);
        if (hover && font.width(row.title) > nameW) book.tooltip(List.of(row.title));
        graphics.drawString(font, row.subtitle, listX + listW - 4 - font.width(row.subtitle), ry + 3, INK_SOFT, false);
        if (!closed) graphics.fill(listX - 2, ry + HEAD_H - 2, listX + listW, ry + HEAD_H - 1, SECTION_LINE);
    }

    /** The line the keyboard is on, or the one shown on the right. */
    Row lit() {
        return cursor >= 0 && cursor < shown.size() ? shown.get(cursor) : null;
    }

    /** Drawn in light ink on dark: the line chosen. */
    boolean negative(Row r) {
        return false;
    }

    Row rowAt(double my) {
        int i = indexAt(my);
        return i < 0 ? null : shown.get(i);
    }

    int indexAt(double my) {
        double y = my - listY + scroll;
        for (int i = 0; i < shown.size(); i++) if (y >= tops[i] && y < tops[i] + height(shown.get(i))) return i;
        return -1;
    }

    void dragBar(double my) {
        scroll = Mth.clamp((my - listY) / listH, 0, 1) * maxScroll();
    }

    int height(Row r) {
        return r.height();
    }

    /** The same line as before, after the list was made again. */
    static boolean same(Row row, Row b) {
        return row.kind() == b.kind()
                && (row.route() == b.route() || row.kind() == Kind.HEADER)
                && Objects.equals(row.target(), b.target())
                && Objects.equals(row.ns(), b.ns())
                && Objects.equals(row.missionKey(), b.missionKey())
                && row.title().getString().equals(b.title().getString());
    }

    private Row kept;

    private boolean searched;

    /** The list is about to be made again: the line it was on is found again afterwards; a search starts at the top. */
    void start(boolean searching) {
        if (cursor >= 0 && cursor < shown.size()) kept = shown.get(cursor);
        if (searching && !searched) scroll = 0;
        searched = searching;
        shown.clear();
    }

    /** Moves over the lines that can be chosen; the list follows. */
    void move(int by) {
        int i = cursor, way = by < 0 ? -1 : 1, left = Math.abs(by), last = cursor;
        if (i < 0 && by < 0) i = shown.size();
        while (left > 0) {
            i += way;
            if (i < 0 || i >= shown.size()) break;
            Kind k = shown.get(i).kind();
            if (k == Kind.UNLOCK) continue;
            last = i;
            left--;
        }
        if (last < 0) return;
        cursor = last;
        keyed = true;
        int top = tops[last], h = height(shown.get(last));
        if (top < scroll) scroll = last <= 1 ? 0 : top;
        if (top + h > scroll + listH) scroll = top + h - listH;
        scroll = Mth.clamp(scroll, 0, maxScroll());
        book.speak(narrate(shown.get(last)));
    }

    String narrate(Row row) {
        String text = row.title().getString();
        if (row.kind() == Kind.HEADER)
            return text + ", " + row.subtitle() + ", "
                    + Component.translatable(
                                    row.route() == 1
                                            ? "screen.guidingwind.narrate.closed"
                                            : "screen.guidingwind.narrate.open")
                            .getString();
        int tier = lockedTier(row);
        if (tier > 0)
            text += ", "
                    + Component.translatable("screen.guidingwind.tier.short", tier)
                            .getString();
        else if (row.cost() != 0) text += ", " + price(row.cost()).text();
        return row.subtitle().isEmpty() ? text : text + ", " + row.subtitle();
    }

    @Override
    boolean key(int key) {
        switch (key) {
            case GLFW.GLFW_KEY_DOWN -> move(1);
            case GLFW.GLFW_KEY_UP -> move(-1);
            case GLFW.GLFW_KEY_PAGE_DOWN -> move(6);
            case GLFW.GLFW_KEY_PAGE_UP -> move(-6);
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> {
                if (cursor < 0 || cursor >= shown.size()) return false;
                choose(shown.get(cursor));
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    @Override
    void layout() {
        tops = new int[shown.size()];
        int y = 0;
        for (int i = 0; i < shown.size(); i++) {
            tops[i] = y;
            y += height(shown.get(i));
        }
        contentH = y;
        scroll = Mth.clamp(scroll, 0, maxScroll());
        if (kept != null && (cursor < 0 || cursor >= shown.size() || !same(kept, shown.get(cursor)))) {
            cursor = -1;
            for (int i = 0; i < shown.size() && cursor < 0; i++) if (same(kept, shown.get(i))) cursor = i;
        }
    }

    /** The text of an empty list. */
    String emptyKey() {
        return "screen.guidingwind.empty";
    }

    /** A row was clicked. */
    void choose(Row row) {
        switch (row.kind()) {
            case HEADER -> {
                if (!CompassScreen.FOLDED_MODS.remove(row.ns())) CompassScreen.FOLDED_MODS.add(row.ns());
                refresh();
            }
            case ACTION -> {
                book.onClose();
                row.action().run();
            }
            default -> {} // the buttons of a row are clickable areas of their own
        }
    }

    @Override
    boolean clicked(double mx, double my, int button) {
        if (maxScroll() > 0 && mx >= listX + listW && mx < listX + listW + 8 && my >= listY && my < listY + listH) {
            draggingBar = true;
            dragBar(my);
            return true;
        }
        Row row = inList(mx, my) ? rowAt(my) : null;
        if (row == null) return false;
        if (button != 0) return false;
        cursor = indexAt(my);
        keyed = false;
        choose(row);
        return true;
    }

    @Override
    boolean dragged(double mx, double my, double dx, double dy) {
        if (draggingBar) dragBar(my);
        return draggingBar;
    }

    @Override
    void released() {
        draggingBar = false;
    }

    @Override
    void scrolled(double mx, double my, double sy) {
        scroll = Mth.clamp(scroll - sy * ROW_H, 0, maxScroll());
    }

    /** "Unlock the next tier", at the top of a chapter that has tiers. */
    void unlockRow(int chapter) {
        // "unlock the next tier" at the top
        if (chapter >= 0 && progress.tiersEnabled() && progress.tier(chapter) < 3) {
            int next = progress.tier(chapter) + 1;
            String how = progress.tierMode() == 1
                    ? Component.translatable("screen.guidingwind.tier.by_quests")
                            .getString()
                    : Component.translatable(
                                    progress.tierMode() == 2
                                            ? "screen.guidingwind.tier.cost_or_quest"
                                            : "screen.guidingwind.tier.cost",
                                    progress.cost(next))
                            .getString();
            shown.add(new Row(
                    Kind.UNLOCK,
                    null,
                    progress.cost(next),
                    Component.translatable("screen.guidingwind.tier.unlock", next),
                    how,
                    new ItemStack(Items.EMERALD),
                    Component.translatable("screen.guidingwind.tier.open", progress.tier(chapter))
                            .getString(),
                    null,
                    "",
                    null,
                    chapter));
        }
    }
}
