package com.repit.guidingwind.client.screen;

import static com.repit.guidingwind.client.screen.Ink.*;

import com.mojang.math.Axis;
import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.client.GuideDef;
import com.repit.guidingwind.client.MobGuide;
import com.repit.guidingwind.client.SafeDraw;
import com.repit.guidingwind.client.WindGuide;
import com.repit.guidingwind.client.screen.CompassScreen.*;
import com.repit.guidingwind.client.wind.WindPacks;
import com.repit.guidingwind.client.wind.WindPreview3D;
import com.repit.guidingwind.client.wind.WindSkin;
import com.repit.guidingwind.network.*;
import java.util.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.*;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.*;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** The left page of the guides: the posters pinned on their board, and the bar under them. */
final class PosterBoard {
    private final GuidesPage page;

    PosterBoard(GuidesPage page) {
        this.page = page;
    }

    private static final ResourceLocation PAPER = GuidingWind.id("textures/gui/poster.png");

    private final Map<String, LivingEntity> bodies = new HashMap<>();

    void drawBoard(GuiGraphics g, int mouseX, int mouseY) {
        int x = page.listX;
        x = tab(
                g,
                x,
                Component.translatable("screen.guidingwind.pick_wind.winds"),
                !GuidesPage.creatures,
                mouseX,
                mouseY,
                () -> page.board(false));
        tab(
                g,
                x + 8,
                Component.translatable("screen.guidingwind.pick_wind.creatures"),
                GuidesPage.creatures,
                mouseX,
                mouseY,
                () -> page.board(true));
        Leading.small(
                page,
                g,
                page.listX + page.listW - 13,
                page.listY - 2,
                SORT,
                GuidesPage.sorted ? "screen.guidingwind.guides.sorted" : "screen.guidingwind.guides.sort",
                mouseX,
                mouseY,
                () -> {
                    GuidesPage.sorted = !GuidesPage.sorted;
                    page.refresh();
                });
        // The cork of the board, then the posters.
        g.fill(page.listX - 3, page.boardTop() - 1, page.listX + page.listW + 3, page.boardBottom() + 1, 0x55301C0E);
        g.enableScissor(page.listX - 3, page.boardTop(), page.listX + page.listW + 3, page.boardBottom());
        for (int i = 0; i < page.cards.size(); i++) {
            GuidesPage.Card c = page.cards.get(i);
            if (page.dragging && c == page.pressed) continue;
            int[] p = page.at(i);
            if (p[1] + GuidesPage.PH < page.boardTop() || p[1] > page.boardBottom()) continue;
            drawPoster(
                    g, c, p[0], p[1], p[2], c == page.open, i == page.cardAt(mouseX, mouseY) && !page.book.menuOpen());
        }
        g.disableScissor();
        if (page.maxBoard() > 0) { // the thread of the scroll, as on the lists
            int sx = page.listX + page.listW + 4,
                    kh =
                            Math.max(
                                    10,
                                    (page.boardBottom() - page.boardTop())
                                            * (page.boardBottom() - page.boardTop())
                                            / (page.boardBottom() - page.boardTop() + page.maxBoard()));
            int ky = page.boardTop()
                    + (int) ((page.boardBottom() - page.boardTop() - kh) * (page.boardScroll / page.maxBoard()));
            g.fill(sx - 1, page.boardTop(), sx + 2, page.boardBottom(), 0x66301C0E);
            g.fill(sx - 1, ky, sx + 2, ky + kh, 0xFFB08A48);
        }
        if (GuidesPage.creatures) { // the parcel bar
            boolean over = page.dragging && page.onBar(mouseX, mouseY);
            int y = page.boardBottom() + 3;
            if (page.dragging)
                raised(g, page.listX - 2, y, page.listX + page.listW + 2, page.listY + page.listH, STRIP, over);
            else sheet(g, page.listX - 2, y, page.listX + page.listW + 2, page.listY + page.listH);
            Component t = Component.translatable(
                    page.dragging
                            ? page.pressed.kind() == GuidesPage.Kind.POSTER
                                    ? "screen.guidingwind.guides.drop"
                                    : "screen.guidingwind.guides.drop_swap"
                            : "screen.guidingwind.guides.bar");
            g.pose().pushPose(); // small, so that it is read whole
            g.pose().translate(page.listX + page.listW / 2f, y + 4, 0);
            g.pose().scale(0.75f, 0.75f, 1);
            String s = page.font.plainSubstrByWidth(t.getString(), (int) ((page.listW - 4) / 0.75f));
            g.drawString(
                    page.font, s, -page.font.width(s) / 2, 0, over ? INK_RED : page.dragging ? INK : INK_SOFT, false);
            g.pose().popPose();
        }
        if (page.dragging && page.pressed != null) { // the poster in hand, a little tilted
            g.pose().pushPose();
            g.pose().translate(0, 0, 300);
            drawPoster(g, page.pressed, mouseX - page.cw() / 2, mouseY - 6, 6, false, true);
            g.pose().popPose();
        }
    }

    /** A word to click, underlined in red when it is the board shown. */
    private int tab(GuiGraphics g, int x, Component name, boolean on, int mouseX, int mouseY, Runnable action) {
        int w = page.font.width(name);
        boolean hover = page.over(mouseX, mouseY, x - 2, page.listY - 1, w + 4, 11);
        g.drawString(page.font, name, x, page.listY + 1, on ? INK_RED : hover ? INK : INK_SOFT, false);
        if (on) g.fill(x, page.listY + 10, x + w, page.listY + 11, INK_RED);
        page.book.hits.add(
                new Hit(x - 2, page.listY - 1, x + w + 2, page.listY + 11, on ? null : action, name.getString()));
        return x + w;
    }

    private static final String[] SORT = {"#######", ".......", "#####..", ".......", "###....", ".......", "#......"};

    private void drawPoster(GuiGraphics g, GuidesPage.Card c, int x, int y, int tilt, boolean chosen, boolean hover) {
        g.pose().pushPose();
        float S = page.scale();
        g.pose().translate(x + page.cw() / 2f, y + 3, 0);
        g.pose().mulPose(Axis.ZP.rotationDegrees(tilt)); // around the pin
        g.pose().scale(S, S, 1);
        g.pose().translate(-GuidesPage.PW / 2f, -4, 0);
        if (hover || chosen) g.fill(-1, 2, GuidesPage.PW + 1, GuidesPage.PH + 1, chosen ? GOLD : 0x80FFF3CE);
        g.blit(PAPER, -4, -3, 0, 0, 64, 64, 64, 64);
        int ix = 6, iy = 9, iw = GuidesPage.PW - 12, ih = GuidesPage.PH - 24;
        if (c.kind() == GuidesPage.Kind.NEW) {
            int cx = GuidesPage.PW / 2, cy = iy + ih / 2;
            g.fill(cx - 8, cy - 1, cx + 9, cy + 2, INK);
            g.fill(cx - 1, cy - 8, cx + 2, cy + 9, INK);
        } else if (c.kind()
                != GuidesPage.Kind.WIND) { // the creature stays on its paper: what would pass its edges is cut
            g.enableScissor(
                    x + Math.round(4 * S),
                    y + Math.round(5 * S),
                    x + Math.round((GuidesPage.PW - 4) * S),
                    y + Math.round((GuidesPage.PH - 15) * S));
            body(g, c, GuidesPage.PW / 2, iy + ih - 2, ih - 4, iw);
            g.disableScissor();
        }
        if (page.favourite(c)) g.drawString(page.font, "\u2605", GuidesPage.PW - 13, 6, 0xFFE0B020, true);
        String n = page.name(c).getString();
        g.pose().pushPose();
        g.pose().translate(GuidesPage.PW / 2f, GuidesPage.PH - 14, 0);
        g.pose().scale(0.9f, 0.9f, 1);
        String cut = page.font.plainSubstrByWidth(n, (int) ((GuidesPage.PW - 6) / 0.9f));
        g.drawString(page.font, cut, -page.font.width(cut) / 2, 0, INK, false);
        g.pose().popPose();
        g.pose().popPose();
        if (c.kind() == GuidesPage.Kind.WIND) { // in screen space: the scene keeps its own projection
            String style = c.id().isEmpty() ? WindGuide.automatic(page.here) : WindSkin.draw(c.id());
            g.pose().pushPose();
            WindPreview3D.draw(
                    g,
                    x + Math.round(ix * S),
                    y + Math.round(iy * S),
                    x + Math.round((ix + iw) * S),
                    y + Math.round((iy + ih) * S),
                    style,
                    WindPacks.of(style));
            g.pose().popPose();
        }
    }

    /** A creature standing still, as drawn on the poster: its look when captured. */
    private void body(GuiGraphics g, GuidesPage.Card c, int cx, int base, int room, int width) {
        var p = page.poster(c);
        String subject = p != null
                ? p.subject()
                : GuideDef.of(c.id()) != null ? GuideDef.of(c.id()).subject() : c.id();
        String key =
                c.kind() + c.id() + (p == null ? "" : p.subject() + p.look().hashCode());
        var e = bodies.computeIfAbsent(key, k -> {
            var m = page.model(subject);
            if (m == null) return null;
            try { // a copy of its own, with the look of the capture
                var copy = SafeDraw.living(m.getType(), page.minecraft.level);
                if (copy != null && p != null) MobGuide.look(copy, p.look());
                if (copy != null && p != null) copy.setItemSlot(EquipmentSlot.MAINHAND, p.held());
                return copy;
            } catch (RuntimeException | LinkageError ex) {
                return m;
            }
        });
        if (e == null || SafeDraw.failed(e.getType())) {
            page.drawIcon(g, Leading.icon(subject), cx, base - room / 2);
            return;
        }
        float scale = Math.min(
                room / Math.max(0.4f, e.getBbHeight()),
                width
                        * 0.8f
                        / Math.max(0.4f, e.getBbWidth() * 1.9f)); // long bodies (a fox, a horse) seen from the side
        var rot = new Quaternionf().rotateZ((float) Math.PI).rotateX(-0.2f).rotateY(2.5f);
        SafeDraw.draw(
                g.pose(),
                e.getType(),
                () -> InventoryScreen.renderEntityInInventory(g, cx, base, scale, new Vector3f(), rot, null, e));
    }
}
