package com.repit.guidingwind.client.screen;

import static com.repit.guidingwind.client.screen.Ink.*;

import com.repit.guidingwind.client.ClientConfig;
import com.repit.guidingwind.client.GuideAccess;
import com.repit.guidingwind.client.GuideDef;
import com.repit.guidingwind.client.WindGuide;
import com.repit.guidingwind.client.screen.CompassScreen.*;
import com.repit.guidingwind.client.wind.MyWindsScreen;
import com.repit.guidingwind.client.wind.WindPacks;
import com.repit.guidingwind.client.wind.WindPreview3D;
import com.repit.guidingwind.client.wind.WindSkin;
import com.repit.guidingwind.network.*;
import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.*;
import net.minecraft.world.item.*;
import org.jetbrains.annotations.Nullable;

/** The right page of the guides: the poster chosen, what can be written on it, where it leads, how to throw it away. */
final class PosterSheet {
    private final GuidesPage page;

    PosterSheet(GuidesPage page) {
        this.page = page;
    }

    void drawPage(GuiGraphics graphics, int mouseX, int mouseY) {
        band(graphics, page.rx - 1, page.ry - 1, page.rx + SplitPage.RW + 1, page.ry + 22);
        sheet(graphics, page.rx, page.top, page.rx + SplitPage.RW, page.bottom);
        if (page.open == null) {
            page.frame(graphics, page.rx, page.top);
            page.text(
                    graphics,
                    Component.translatable("screen.guidingwind.choose.guides"),
                    page.rx + 2,
                    page.ry + 1,
                    SplitPage.RW - 4,
                    2,
                    CREAM);
            return;
        }
        var poster = page.poster(page.open);
        drawTitle(graphics, poster);
        drawStar(graphics, page.open, mouseX, mouseY);
        int modelH = poster != null ? 50 : 72; // below the model, what can be written
        drawModel(graphics, modelH);
        int y = page.top + modelH + 2;
        if (poster != null) drawFields(graphics, poster, y, mouseX, mouseY);
        else
            page.text(
                    graphics, story(page.open), page.rx + 4, y, SplitPage.RW - 8, (page.bottom - y - 2) / 10, INK_SOFT);
        page.frame(graphics, page.rx, page.top);
        drawButtons(graphics, mouseX, mouseY);
    }

    /** Its name, and what it is when that says more (its species), on one line. */
    private void drawTitle(GuiGraphics graphics, @Nullable GuideAccess.Poster poster) {
        String title = page.name(page.open).getString(),
                kind = poster != null ? GuideDef.name(poster.subject()).getString() : "";
        boolean both = !kind.isEmpty() && !kind.equals(title);
        int kindW = both ? Math.min(SplitPage.RW / 2, page.font.width(kind)) : 0;
        graphics.drawString(
                page.font, page.fit(title, SplitPage.RW - 20 - kindW), page.rx + 3, page.ry + 7, CREAM, false);
        if (both)
            graphics.drawString(page.font, page.fit(kind, kindW), starX() - 4 - kindW, page.ry + 7, BAND_SOFT, false);
    }

    private int starX() {
        return page.rx + SplitPage.RW - 13;
    }

    /** The star of the favourites. */
    private void drawStar(GuiGraphics graphics, GuidesPage.Card card, int mouseX, int mouseY) {
        int x = starX(), y = page.ry + 3;
        boolean favourite = page.favourite(card), hover = page.over(mouseX, mouseY, x - 2, y, 14, 14);
        Ink.star(graphics, x, page.ry + 6, favourite ? GOLD : hover ? CREAM : BAND_SOFT);
        Component name = Component.translatable(
                favourite ? "screen.guidingwind.favorites.remove" : "screen.guidingwind.favorites.add");
        if (hover)
            page.book.tooltip(List.of(
                    name,
                    Component.translatable("screen.guidingwind.favorites.hint").withStyle(ChatFormatting.GRAY)));
        page.book.hits.add(new Hit(x - 2, y, x + 12, y + 14, () -> page.star(card), name.getString()));
    }

    /** The wind or the creature, at the top of the frame. */
    private void drawModel(GuiGraphics graphics, int h) {
        int left = page.rx, right = page.rx + SplitPage.RW, bottom = page.top + h;
        graphics.enableScissor(left + 1, page.top + 1, right - 1, bottom);
        if (page.open.kind() == GuidesPage.Kind.WIND) {
            String style = page.open.id().isEmpty() ? WindGuide.automatic(page.here) : WindSkin.draw(page.open.id());
            WindPreview3D.draw(graphics, left + 6, page.top + 4, right - 6, bottom - 2, style, WindPacks.of(style));
        } else {
            GuideDef guide = GuideDef.of(page.open.choice());
            String subject = guide == null ? page.open.id() : guide.subject();
            page.drawMob(graphics, subject, Leading.icon(subject), bottom - 6);
        }
        graphics.disableScissor();
    }

    /** What the player writes on a poster: its name, its price, what it holds, its story. */
    private void drawFields(GuiGraphics graphics, GuideAccess.Poster poster, int y, int mouseX, int mouseY) {
        String name = poster.name().isEmpty() ? GuideDef.name(poster.subject()).getString() : poster.name();
        y = line(graphics, "name", Component.translatable("screen.guidingwind.guides.name"), name, y, mouseX, mouseY);
        String price = String.valueOf(poster.price());
        y = line(
                graphics, "price", Component.translatable("screen.guidingwind.guides.price"), price, y, mouseX, mouseY);
        y = held(graphics, poster, y, mouseX, mouseY);
        lore(graphics, poster, y + 1, mouseX, mouseY);
    }

    // ---- the buttons under the frame

    private static final int SMALL_W = 20;

    /** Choose it everywhere, or where (four places open above the button); its settings; throw it away. */
    private void drawButtons(GuiGraphics graphics, int mouseX, int mouseY) {
        List<String> where = places(page.open);
        Component everywhere = Component.translatable("screen.guidingwind.guides.everywhere_go");
        int everywhereW = page.font.width(everywhere) + 8, whereW = SplitPage.RW - everywhereW - 2 * SMALL_W - 6;
        int whereX = page.rx + everywhereW + 2, settingsX = whereX + whereW + 2;
        drawEverywhere(graphics, everywhere, everywhereW, where, mouseX, mouseY);
        Component places = Component.translatable(
                placesOpen ? "screen.guidingwind.guides.where_open" : "screen.guidingwind.guides.where");
        page.book.button(
                graphics,
                whereX,
                page.foot,
                whereW,
                page.fit(places, whereW - 6),
                Style.WAX,
                mouseX,
                mouseY,
                () -> placesOpen = !placesOpen);
        drawSettings(graphics, settingsX, mouseX, mouseY);
        drawDelete(graphics, settingsX + SMALL_W + 2, mouseX, mouseY);
        if (placesOpen) drawPlaces(graphics, whereX, whereW, where, mouseX, mouseY);
    }

    /** Lit, as a place is, when the guide leads everywhere already. */
    private void drawEverywhere(
            GuiGraphics graphics, Component name, int w, List<String> where, int mouseX, int mouseY) {
        int x = page.rx, y = page.foot;
        List<String> can = allowed(page.open);
        boolean everywhere = where.containsAll(can);
        if (everywhere) {
            graphics.fill(x, y, x + w, y + BTN_H, BAND);
            graphics.fill(x, y, x + 2, y + BTN_H, GOLD);
            graphics.drawString(
                    page.font, name, x + (w - page.font.width(name)) / 2 + 1, y + (BTN_H - 8) / 2, CREAM, false);
        } else
            page.book.button(graphics, x, y, w, name.getString(), Style.WAX, mouseX, mouseY, () -> {
                placesOpen = false;
                choose(page.open, allowed(page.open));
            });
        if (!page.over(mouseX, mouseY, x, y, w, BTN_H)) return;
        if (can.size() < WindPacks.PLACES.size()) {
            List<String> names =
                    can.stream().map(p -> MyWindsScreen.place(p).getString()).toList();
            page.book.tooltip(
                    List.of(Component.translatable("screen.guidingwind.guides.only", String.join(", ", names))));
        } else
            page.book.tooltip(List.of(Component.translatable(
                    everywhere
                            ? "screen.guidingwind.guides.everywhere"
                            : "screen.guidingwind.guides.everywhere_hint")));
    }

    /** The server may keep the guides' settings to itself. */
    private void drawSettings(GuiGraphics graphics, int x, int mouseX, int mouseY) {
        boolean may = page.open.kind() == GuidesPage.Kind.WIND || GuideAccess.creative() || GuideAccess.tweaks();
        Component name = Component.translatable(
                may ? "screen.guidingwind.guides.settings" : "screen.guidingwind.guides.settings_no");
        drawSmall(graphics, x, "", GEAR, name, may ? page::settings : null, mouseX, mouseY);
    }

    /** Only the player's own posters and winds, after a second click. */
    private void drawDelete(GuiGraphics graphics, int x, int mouseX, int mouseY) {
        Component why = deletable(page.open);
        boolean sure = System.currentTimeMillis() - askedDelete < 3000 && page.open.equals(toDelete);
        Component name = why != null
                ? why
                : Component.translatable(
                        sure ? "screen.guidingwind.guides.delete_sure" : "screen.guidingwind.guides.delete");
        drawSmall(
                graphics,
                x,
                sure ? "?" : "",
                sure ? null : BIN,
                name,
                why == null ? this::delete : null,
                mouseX,
                mouseY);
    }

    /** A small button with a picture, or a sign when it has none; without action it is locked. */
    private void drawSmall(
            GuiGraphics graphics,
            int x,
            String sign,
            @Nullable String[] picture,
            Component name,
            @Nullable Runnable action,
            int mouseX,
            int mouseY) {
        Style style = action != null ? Style.WAX : Style.LOCKED;
        page.book.button(graphics, x, page.foot, SMALL_W, sign, style, mouseX, mouseY, action);
        page.book.name(name);
        if (picture != null)
            pixels(
                    graphics,
                    picture,
                    x + (SMALL_W - 7) / 2,
                    page.foot + (BTN_H - 7) / 2,
                    action != null ? CREAM : INK_SOFT);
        if (page.over(mouseX, mouseY, x, page.foot, SMALL_W, BTN_H)) page.book.tooltip(List.of(name));
    }

    boolean placesOpen;

    private long askedDelete;

    private GuidesPage.Card toDelete;

    /** Why it cannot be thrown away (null: it can): only what the player made or captured. */
    private Component deletable(GuidesPage.Card card) {
        if (card.kind() == GuidesPage.Kind.POSTER) return null;
        if (card.kind() == GuidesPage.Kind.WIND && WindPacks.customs().contains(card.id())) return null;
        return Component.translatable("screen.guidingwind.guides.delete_no");
    }

    private void delete() {
        if (page.open == null || deletable(page.open) != null) return;
        page.field = null;
        // the first click only asks
        if (!page.open.equals(toDelete) || System.currentTimeMillis() - askedDelete > 3000) {
            toDelete = page.open;
            askedDelete = System.currentTimeMillis();
            return;
        }
        if (page.open.kind() == GuidesPage.Kind.POSTER) page.send("delete", page.open.id(), new CompoundTag());
        else {
            WindPacks.forget(page.open.id());
            WindPacks.save();
        }
        page.book.speak(Component.translatable("screen.guidingwind.guides.deleted", page.name(page.open))
                .getString());
        toDelete = null;
        page.open = null;
        GuidesPage.SHOWN.remove(GuidesPage.creatures);
        page.refresh();
    }

    /** The four kinds of place, risen above the button: lit where it leads; a click adds or takes away that place. */
    private void drawPlaces(GuiGraphics graphics, int x, int w, List<String> where, int mouseX, int mouseY) {
        graphics.pose().pushPose();
        graphics.pose().translate(0, 0, 400);
        int h = 13, y = page.foot - 2 - WindPacks.PLACES.size() * h;
        int pw = Math.max(
                w,
                WindPacks.PLACES.stream()
                        .mapToInt(pl -> page.font.width(MyWindsScreen.place(pl)) + 12)
                        .max()
                        .orElse(w));
        int px = Math.min(x, page.rx + SplitPage.RW - pw);
        graphics.fill(px - 2, y - 2, px + pw + 2, page.foot - 1, 0xF0241208);
        List<String> can = allowed(page.open), auto = page.byAutomatic(page.open);
        for (String pl : WindPacks.PLACES) {
            boolean on = where.contains(pl),
                    hover = page.over(mouseX, mouseY, px, y, pw, h - 1),
                    fits = can.contains(pl),
                    picked = auto.contains(pl);
            if (!fits) { // the guide is kept to other places
                graphics.fill(px, y, px + pw, y + h - 1, 0xFF3A2A1C);
                Component n = MyWindsScreen.place(pl);
                graphics.drawString(page.font, page.fit(n, pw - 8), px + 5, y + 2, 0xFF7A6A58, false);
                if (hover) page.book.tooltip(List.of(Component.translatable("screen.guidingwind.guides.not_here")));
                y += h;
                continue;
            }
            if (on || picked) { // pressed: chosen here, or picked here by Automatic (a lighter press)
                graphics.fill(px, y, px + pw, y + h - 1, picked ? 0xFF6E4A2A : BAND);
                graphics.fill(px, y, px + 2, y + h - 1, picked ? BAND_SOFT : GOLD);
            } else raised(graphics, px, y, px + pw, y + h - 1, STRIP, hover);
            Component name = MyWindsScreen.place(pl);
            graphics.drawString(
                    page.font,
                    page.fit(name, pw - 8),
                    px + 5,
                    y + 2,
                    on || picked ? CREAM : hover ? INK_RED : INK,
                    false);
            // picked by Automatic: a click makes it chosen
            page.book.hits.add(new Hit(px, y, px + pw, y + h - 1, () -> togglePlace(pl, on), name.getString()));
            if (picked && hover)
                page.book.tooltip(List.of(Component.translatable("screen.guidingwind.guides.by_automatic")));
            if (pl.equals(page.here) && hover)
                page.book.tooltip(List.of(Component.translatable("screen.guidingwind.winds.here")));
            y += h;
        }
        graphics.pose().popPose();
    }

    /** The places this card may lead in: a wind everywhere; a guide where its maker allowed it. */
    private List<String> allowed(GuidesPage.Card card) {
        if (card.kind() == GuidesPage.Kind.WIND) return WindPacks.PLACES;
        return WindPacks.PLACES.stream()
                .filter(pl -> GuideAccess.fits(card.choice(), pl))
                .toList();
    }

    private void togglePlace(String place, boolean on) {
        if (!on) {
            choose(page.open, List.of(place));
            return;
        }
        ClientConfig.GUIDE.set("");
        GuideDef.chooseFor(place, ""); // that place goes back to its wind
        if (page.open.kind() == GuidesPage.Kind.WIND) WindPacks.choose(place, null);
        WindPacks.save();
        ClientConfig.SPEC.save();
    }

    private static final String[] BIN = {"..###..", "#######", ".#####.", ".#.#.#.", ".#.#.#.", ".#.#.#.", "..###.."};

    private static final String[] GEAR = {"..#.#..", ".#####.", "##...##", ".#...#.", "##...##", ".#####.", "..#.#.."};

    /** A line of the poster that can be written on: its label, then its value (with the line being written). */
    private int line(GuiGraphics graphics, String key, Component label, String value, int y, int mouseX, int mouseY) {
        boolean editing = key.equals(page.field),
                hover = page.over(mouseX, mouseY, page.rx + 2, y, SplitPage.RW - 4, 11);
        graphics.drawString(page.font, label, page.rx + 4, y + 2, INK_SOFT, false);
        int vx = page.rx + 6 + page.font.width(label), vw = page.rx + SplitPage.RW - 4 - vx;
        if (editing || hover)
            graphics.fill(vx - 2, y, page.rx + SplitPage.RW - 3, y + 11, editing ? FIELD_EDITED : FIELD);
        String shown = editing ? page.draft + (System.currentTimeMillis() / 400 % 2 == 0 ? "_" : "") : value;
        graphics.drawString(
                page.font, page.font.plainSubstrByWidth(shown, vw, editing), vx, y + 2, editing ? INK_RED : INK, false);
        page.book.hits.add(new Hit(
                page.rx + 2, y, page.rx + SplitPage.RW - 2, y + 11, () -> page.write(key, value), label.getString()));
        if (hover && key.equals("price"))
            page.book.tooltip(List.of(Component.translatable("screen.guidingwind.guides.price_wip")
                    .withStyle(ChatFormatting.GOLD)));
        return y + 12;
    }

    /** What it holds, written as the other lines: its label, a small picture of the item and its name; a click gives it another. */
    private int held(GuiGraphics graphics, GuideAccess.Poster poster, int y, int mouseX, int mouseY) {
        Component label = Component.translatable("screen.guidingwind.guides.holds");
        boolean hover = page.over(mouseX, mouseY, page.rx + 2, y, SplitPage.RW - 4, 11);
        graphics.drawString(page.font, label, page.rx + 4, y + 2, INK_SOFT, false);
        int vx = page.rx + 6 + page.font.width(label);
        if (hover) graphics.fill(vx - 2, y, page.rx + SplitPage.RW - 3, y + 11, FIELD);
        String what;
        if (poster.held().isEmpty())
            what = Component.translatable("screen.guidingwind.guide.nothing").getString();
        else {
            graphics.pose().pushPose();
            graphics.pose().translate(vx, y + 1, 0);
            graphics.pose().scale(0.6f, 0.6f, 1);
            graphics.renderItem(poster.held(), 0, 0);
            graphics.pose().popPose();
            vx += 12;
            what = poster.held().getHoverName().getString();
        }
        graphics.drawString(
                page.font,
                page.font.plainSubstrByWidth(what, page.rx + SplitPage.RW - 4 - vx),
                vx,
                y + 2,
                poster.held().isEmpty() ? INK_SOFT : INK,
                false);
        page.book.hits.add(new Hit(
                page.rx + 2, y, page.rx + SplitPage.RW - 2, y + 11, () -> page.hold(poster), label.getString()));
        if (hover)
            page.book.tooltip(List.of(
                    Component.translatable("screen.guidingwind.guides.give_item"),
                    Component.translatable(
                                    GuideAccess.creative()
                                            ? "screen.guidingwind.guides.give_any"
                                            : "screen.guidingwind.guides.give_own")
                            .withStyle(ChatFormatting.GRAY)));
        return y + 12;
    }

    private void lore(GuiGraphics graphics, GuideAccess.Poster poster, int y, int mouseX, int mouseY) {
        boolean editing = "lore".equals(page.field),
                hover = page.over(mouseX, mouseY, page.rx + 2, y, SplitPage.RW - 4, page.bottom - y - 2);
        if (editing || hover)
            graphics.fill(
                    page.rx + 3, y - 1, page.rx + SplitPage.RW - 3, page.bottom - 2, editing ? FIELD_EDITED : FIELD);
        String text = editing
                ? page.draft + (System.currentTimeMillis() / 400 % 2 == 0 ? "_" : "")
                : poster.lore().isEmpty()
                        ? Component.translatable("screen.guidingwind.guides.lore_empty")
                                .getString()
                        : poster.lore();
        page.text(
                graphics,
                Component.literal(text),
                page.rx + 5,
                y + 1,
                SplitPage.RW - 10,
                Math.max(1, (page.bottom - y - 3) / 10),
                editing ? INK_RED : poster.lore().isEmpty() ? INK_SOFT : INK);
        page.book.hits.add(new Hit(
                page.rx + 2,
                y,
                page.rx + SplitPage.RW - 2,
                page.bottom - 2,
                () -> page.write("lore", poster.lore()),
                Component.translatable("screen.guidingwind.guides.lore").getString()));
    }

    private Component story(GuidesPage.Card card) {
        String key = "screen.guidingwind.lore."
                + (card.id().isEmpty()
                        ? "automatic"
                        : card.id().replace(':', '.').replace('/', '.'));
        if (I18n.exists(key)) return Component.translatable(key);
        if (card.kind() == GuidesPage.Kind.OTHER) {
            var id = ResourceLocation.tryParse(card.id());
            var pack = id == null ? null : WindPacks.all().get(id);
            if (pack != null && pack.guide() != null && pack.guide().has("lore"))
                return Component.literal(pack.guide().get("lore").getAsString());
            return Component.translatable("screen.guidingwind.lore.creature", page.name(card));
        }
        return Component.translatable(
                card.kind() == GuidesPage.Kind.NEW
                        ? "screen.guidingwind.guides.new_hint"
                        : "screen.guidingwind.lore.wind");
    }

    /** The places it leads in now; all four: everywhere. */
    private List<String> places(GuidesPage.Card card) {
        List<String> out = new ArrayList<>();
        String global = ClientConfig.GUIDE.get().trim();
        for (String place : WindPacks.PLACES) {
            String chosen = global.isEmpty() ? GuideDef.chosenFor(place) : global;
            String w = WindPacks.chosen(place);
            if (card.kind() != GuidesPage.Kind.WIND
                    ? card.choice().equals(chosen)
                    : chosen.isEmpty()
                            && (card.id().isEmpty()
                                    ? w == null
                                    : w != null && WindSkin.base(w).equals(card.id()))) out.add(place);
        }
        return out;
    }

    void choose(GuidesPage.Card card, List<String> where) {
        ClientConfig.GUIDE.set(""); // one choice for everywhere would hide the others
        for (String place : where) {
            GuideDef.chooseFor(place, card.kind() == GuidesPage.Kind.WIND ? "" : card.choice());
            if (card.kind() == GuidesPage.Kind.WIND)
                WindPacks.choose(place, card.id().isEmpty() ? null : card.id());
        }
        WindPacks.save();
        ClientConfig.SPEC.save();
        page.book.speak(Component.translatable("screen.guidingwind.guides.chosen", page.name(card))
                .getString());
    }
}
