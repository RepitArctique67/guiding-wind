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

    void drawBoard(GuiGraphics graphics, int mouseX, int mouseY) {
        int x = page.listX;
        x = tab(
                graphics,
                x,
                Component.translatable("screen.guidingwind.pick_wind.winds"),
                !GuidesPage.creatures,
                mouseX,
                mouseY,
                () -> page.board(false));
        tab(
                graphics,
                x + 8,
                Component.translatable("screen.guidingwind.pick_wind.creatures"),
                GuidesPage.creatures,
                mouseX,
                mouseY,
                () -> page.board(true));
        Leading.small(
                page,
                graphics,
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
        graphics.fill(
                page.listX - 3, page.boardTop() - 1, page.listX + page.listW + 3, page.boardBottom() + 1, 0x55301C0E);
        graphics.enableScissor(page.listX - 3, page.boardTop(), page.listX + page.listW + 3, page.boardBottom());
        for (int i = 0; i < page.cards.size(); i++) {
            GuidesPage.Card card = page.cards.get(i);
            if (page.dragging && card == page.pressed) continue;
            int[] p = page.at(i);
            if (p[1] + GuidesPage.PH < page.boardTop() || p[1] > page.boardBottom()) continue;
            drawPoster(
                    graphics,
                    card,
                    p[0],
                    p[1],
                    p[2],
                    card == page.open,
                    i == page.cardAt(mouseX, mouseY) && !page.book.menuOpen());
        }
        graphics.disableScissor();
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
            graphics.fill(sx - 1, page.boardTop(), sx + 2, page.boardBottom(), SCROLL_GROOVE);
            graphics.fill(sx - 1, ky, sx + 2, ky + kh, KNOB);
        }
        if (GuidesPage.creatures) { // the parcel bar
            boolean over = page.dragging && page.onBar(mouseX, mouseY);
            int y = page.boardBottom() + 3;
            if (page.dragging)
                raised(graphics, page.listX - 2, y, page.listX + page.listW + 2, page.listY + page.listH, STRIP, over);
            else sheet(graphics, page.listX - 2, y, page.listX + page.listW + 2, page.listY + page.listH);
            Component t = Component.translatable(
                    page.dragging
                            ? page.pressed.kind() == GuidesPage.Kind.POSTER
                                    ? "screen.guidingwind.guides.drop"
                                    : "screen.guidingwind.guides.drop_swap"
                            : "screen.guidingwind.guides.bar");
            graphics.pose().pushPose(); // small, so that it is read whole
            graphics.pose().translate(page.listX + page.listW / 2f, y + 4, 0);
            graphics.pose().scale(0.75f, 0.75f, 1);
            String s = page.font.plainSubstrByWidth(t.getString(), (int) ((page.listW - 4) / 0.75f));
            graphics.drawString(
                    page.font, s, -page.font.width(s) / 2, 0, over ? INK_RED : page.dragging ? INK : INK_SOFT, false);
            graphics.pose().popPose();
        }
        if (page.dragging && page.pressed != null) { // the poster in hand, a little tilted
            graphics.pose().pushPose();
            graphics.pose().translate(0, 0, 300);
            drawPoster(graphics, page.pressed, mouseX - page.cw() / 2, mouseY - 6, 6, false, true);
            graphics.pose().popPose();
        }
    }

    /** A word to click, underlined in red when it is the board shown. */
    private int tab(GuiGraphics graphics, int x, Component name, boolean on, int mouseX, int mouseY, Runnable action) {
        int w = page.font.width(name);
        boolean hover = page.over(mouseX, mouseY, x - 2, page.listY - 1, w + 4, 11);
        graphics.drawString(page.font, name, x, page.listY + 1, on ? INK_RED : hover ? INK : INK_SOFT, false);
        if (on) graphics.fill(x, page.listY + 10, x + w, page.listY + 11, INK_RED);
        page.book.hits.add(
                new Hit(x - 2, page.listY - 1, x + w + 2, page.listY + 11, on ? null : action, name.getString()));
        return x + w;
    }

    private static final String[] SORT = {"#######", ".......", "#####..", ".......", "###....", ".......", "#......"};

    private void drawPoster(
            GuiGraphics graphics, GuidesPage.Card card, int x, int y, int tilt, boolean chosen, boolean hover) {
        graphics.pose().pushPose();
        float scale = page.scale();
        graphics.pose().translate(x + page.cw() / 2f, y + 3, 0);
        graphics.pose().mulPose(Axis.ZP.rotationDegrees(tilt)); // around the pin
        graphics.pose().scale(scale, scale, 1);
        graphics.pose().translate(-GuidesPage.PW / 2f, -4, 0);
        if (hover || chosen) graphics.fill(-1, 2, GuidesPage.PW + 1, GuidesPage.PH + 1, chosen ? GOLD : 0x80FFF3CE);
        graphics.blit(PAPER, -4, -3, 0, 0, 64, 64, 64, 64);
        int ix = 6, iy = 9, iw = GuidesPage.PW - 12, ih = GuidesPage.PH - 24;
        if (card.kind() == GuidesPage.Kind.NEW) {
            int cx = GuidesPage.PW / 2, cy = iy + ih / 2;
            graphics.fill(cx - 8, cy - 1, cx + 9, cy + 2, INK);
            graphics.fill(cx - 1, cy - 8, cx + 2, cy + 9, INK);
        } else if (card.kind()
                != GuidesPage.Kind.WIND) { // the creature stays on its paper: what would pass its edges is cut
            graphics.enableScissor(
                    x + Math.round(4 * scale),
                    y + Math.round(5 * scale),
                    x + Math.round((GuidesPage.PW - 4) * scale),
                    y + Math.round((GuidesPage.PH - 15) * scale));
            body(graphics, card, GuidesPage.PW / 2, iy + ih - 2, ih - 4, iw);
            graphics.disableScissor();
        }
        if (page.favourite(card)) graphics.drawString(page.font, "\u2605", GuidesPage.PW - 13, 6, STAR_GOLD, true);
        String n = page.name(card).getString();
        graphics.pose().pushPose();
        graphics.pose().translate(GuidesPage.PW / 2f, GuidesPage.PH - 14, 0);
        graphics.pose().scale(0.9f, 0.9f, 1);
        String cut = page.font.plainSubstrByWidth(n, (int) ((GuidesPage.PW - 6) / 0.9f));
        graphics.drawString(page.font, cut, -page.font.width(cut) / 2, 0, INK, false);
        graphics.pose().popPose();
        graphics.pose().popPose();
        if (card.kind() == GuidesPage.Kind.WIND) { // in screen space: the scene keeps its own projection
            String style = card.id().isEmpty() ? WindGuide.automatic(page.here) : WindSkin.draw(card.id());
            graphics.pose().pushPose();
            WindPreview3D.draw(
                    graphics,
                    x + Math.round(ix * scale),
                    y + Math.round(iy * scale),
                    x + Math.round((ix + iw) * scale),
                    y + Math.round((iy + ih) * scale),
                    style,
                    WindPacks.of(style));
            graphics.pose().popPose();
        }
    }

    /** A creature standing still, as drawn on the poster: its look when captured. */
    private void body(GuiGraphics graphics, GuidesPage.Card card, int cx, int base, int room, int width) {
        var poster = page.poster(card);
        String subject = poster != null
                ? poster.subject()
                : GuideDef.of(card.id()) != null ? GuideDef.of(card.id()).subject() : card.id();
        String key = card.kind()
                + card.id()
                + (poster == null ? "" : poster.subject() + poster.look().hashCode());
        var entity = bodies.computeIfAbsent(key, k -> {
            var model = page.model(subject);
            if (model == null) return null;
            try { // a copy of its own, with the look of the capture
                var copy = SafeDraw.living(model.getType(), page.minecraft.level);
                if (copy != null && poster != null) MobGuide.look(copy, poster.look());
                if (copy != null && poster != null) copy.setItemSlot(EquipmentSlot.MAINHAND, poster.held());
                return copy;
            } catch (RuntimeException | LinkageError ex) {
                // the copy cannot be made: the shared model is shown, without the look of the capture
                return model;
            }
        });
        if (entity == null || SafeDraw.failed(entity.getType())) {
            page.drawIcon(graphics, Leading.icon(subject), cx, base - room / 2);
            return;
        }
        float scale = Math.min(
                room / Math.max(0.4f, entity.getBbHeight()),
                width
                        * 0.8f
                        // long bodies (a fox, a horse) seen from the side
                        / Math.max(0.4f, entity.getBbWidth() * 1.9f));
        var rot = new Quaternionf().rotateZ((float) Math.PI).rotateX(-0.2f).rotateY(2.5f);
        SafeDraw.draw(
                graphics.pose(),
                entity.getType(),
                () -> InventoryScreen.renderEntityInInventory(
                        graphics, cx, base, scale, new Vector3f(), rot, null, entity));
    }
}
