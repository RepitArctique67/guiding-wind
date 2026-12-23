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

/** The right page of the guides: the poster chosen, what can be written on it, where it leads, how to throw it away. */
final class PosterSheet {
    private final GuidesPage page;

    PosterSheet(GuidesPage page) {
        this.page = page;
    }

    void drawPage(GuiGraphics g, int mouseX, int mouseY) {
        band(g, page.rx - 1, page.ry - 1, page.rx + SplitPage.RW + 1, page.ry + 22);
        sheet(g, page.rx, page.top, page.rx + SplitPage.RW, page.bottom);
        if (page.open == null) {
            page.frame(g, page.rx, page.top);
            page.text(
                    g,
                    Component.translatable("screen.guidingwind.choose.guides"),
                    page.rx + 2,
                    page.ry + 1,
                    SplitPage.RW - 4,
                    2,
                    CREAM);
            return;
        }
        var p = page.poster(page.open);
        // Its name, and what it is when that says more (its species), on one line.
        String title = page.name(page.open).getString(),
                kind = p != null ? GuideDef.name(p.subject()).getString() : "";
        boolean both = !kind.isEmpty() && !kind.equals(title);
        int kw = both ? Math.min(SplitPage.RW / 2, page.font.width(kind)) : 0;
        int starX = page.rx + SplitPage.RW - 13;
        g.drawString(page.font, page.fit(title, SplitPage.RW - 20 - kw), page.rx + 3, page.ry + 7, CREAM, false);
        if (both) g.drawString(page.font, page.fit(kind, kw), starX - 4 - kw, page.ry + 7, BAND_SOFT, false);
        boolean fav = page.favourite(page.open), overStar = page.over(mouseX, mouseY, starX - 2, page.ry + 3, 14, 14);
        Ink.star(g, starX, page.ry + 6, fav ? GOLD : overStar ? CREAM : BAND_SOFT);
        Component favName = Component.translatable(
                fav ? "screen.guidingwind.favorites.remove" : "screen.guidingwind.favorites.add");
        if (overStar)
            page.book.tooltip(List.of(
                    favName,
                    Component.translatable("screen.guidingwind.favorites.hint").withStyle(ChatFormatting.GRAY)));
        GuidesPage.Card starred = page.open;
        page.book.hits.add(new Hit(
                starX - 2, page.ry + 3, starX + 12, page.ry + 17, () -> page.star(starred), favName.getString()));
        int mh = p != null ? 50 : 72; // the model; below it, what can be written
        g.enableScissor(page.rx + 1, page.top + 1, page.rx + SplitPage.RW - 1, page.top + mh);
        if (page.open.kind() == GuidesPage.Kind.WIND) {
            String style = page.open.id().isEmpty() ? WindGuide.automatic(page.here) : WindSkin.draw(page.open.id());
            WindPreview3D.draw(
                    g,
                    page.rx + 6,
                    page.top + 4,
                    page.rx + SplitPage.RW - 6,
                    page.top + mh - 2,
                    style,
                    WindPacks.of(style));
        } else {
            GuideDef d = GuideDef.of(page.open.choice());
            String subject = d == null ? page.open.id() : d.subject();
            page.drawMob(g, subject, Leading.icon(subject), page.top + mh - 6);
        }
        g.disableScissor();
        int y = page.top + mh + 2;
        if (p != null) {
            y = line(
                    g,
                    "name",
                    Component.translatable("screen.guidingwind.guides.name"),
                    p.name().isEmpty() ? GuideDef.name(p.subject()).getString() : p.name(),
                    y,
                    mouseX,
                    mouseY);
            y = line(
                    g,
                    "price",
                    Component.translatable("screen.guidingwind.guides.price"),
                    String.valueOf(p.price()),
                    y,
                    mouseX,
                    mouseY);
            y = held(g, p, y, mouseX, mouseY);
            lore(g, p, y + 1, mouseX, mouseY);
        } else page.text(g, story(page.open), page.rx + 4, y, SplitPage.RW - 8, (page.bottom - y - 2) / 10, INK_SOFT);
        page.frame(g, page.rx, page.top);
        // Choose it: everywhere, or where (four places open above the button); its settings.
        List<String> where = places(page.open), can = allowed(page.open);
        boolean everywhere = where.containsAll(can);
        Component all = Component.translatable("screen.guidingwind.guides.everywhere_go"),
                one =
                        Component.translatable(
                                placesOpen
                                        ? "screen.guidingwind.guides.where_open"
                                        : "screen.guidingwind.guides.where");
        int w1 = page.font.width(all) + 8, w3 = 20, w2 = SplitPage.RW - w1 - 2 * w3 - 6, x = page.rx;
        if (everywhere) { // already leading everywhere: the button is lit, as a place is
            g.fill(x, page.foot, x + w1, page.foot + BTN_H, BAND);
            g.fill(x, page.foot, x + 2, page.foot + BTN_H, GOLD);
            g.drawString(
                    page.font, all, x + (w1 - page.font.width(all)) / 2 + 1, page.foot + (BTN_H - 8) / 2, CREAM, false);
        } else
            page.book.button(g, x, page.foot, w1, all.getString(), Style.WAX, mouseX, mouseY, () -> {
                placesOpen = false;
                choose(page.open, allowed(page.open));
            });
        if (page.over(mouseX, mouseY, x, page.foot, w1, BTN_H))
            page.book.tooltip(
                    can.size() < WindPacks.PLACES.size()
                            ? List.of(Component.translatable(
                                    "screen.guidingwind.guides.only",
                                    String.join(
                                            ", ",
                                            can.stream()
                                                    .map(pl -> MyWindsScreen.place(pl)
                                                            .getString())
                                                    .toList())))
                            : List.of(Component.translatable(
                                    everywhere
                                            ? "screen.guidingwind.guides.everywhere"
                                            : "screen.guidingwind.guides.everywhere_hint")));
        x += w1 + 2;
        int whereX = x;
        page.book.button(
                g, x, page.foot, w2, page.fit(one, w2 - 6), Style.WAX, mouseX, mouseY, () -> placesOpen = !placesOpen);
        x += w2 + 2;
        boolean may = page.open.kind() == GuidesPage.Kind.WIND
                || GuideAccess.creative()
                || GuideAccess.tweaks(); // the server may keep the guides' settings to itself
        page.book.button(
                g, x, page.foot, w3, "", may ? Style.WAX : Style.LOCKED, mouseX, mouseY, may ? page::settings : null);
        Component gear = Component.translatable(
                may ? "screen.guidingwind.guides.settings" : "screen.guidingwind.guides.settings_no");
        page.book.name(gear);
        pixels(g, GEAR, x + (w3 - 7) / 2, page.foot + (BTN_H - 7) / 2, may ? CREAM : INK_SOFT);
        if (page.over(mouseX, mouseY, x, page.foot, w3, BTN_H)) page.book.tooltip(List.of(gear));
        x += w3 + 2;
        // Throw it away: the player's own posters and winds only, after a second click.
        Component why = deletable(page.open);
        boolean sure = System.currentTimeMillis() - askedDelete < 3000 && page.open.equals(toDelete);
        page.book.button(
                g,
                x,
                page.foot,
                w3,
                sure ? "?" : "",
                why == null ? Style.WAX : Style.LOCKED,
                mouseX,
                mouseY,
                why == null ? this::delete : null);
        page.book.name(
                why != null
                        ? why
                        : Component.translatable(
                                sure ? "screen.guidingwind.guides.delete_sure" : "screen.guidingwind.guides.delete"));
        if (!sure) pixels(g, BIN, x + (w3 - 7) / 2, page.foot + (BTN_H - 7) / 2, why == null ? CREAM : INK_SOFT);
        if (page.over(mouseX, mouseY, x, page.foot, w3, BTN_H))
            page.book.tooltip(List.of(
                    why != null
                            ? why
                            : Component.translatable(
                                    sure
                                            ? "screen.guidingwind.guides.delete_sure"
                                            : "screen.guidingwind.guides.delete")));
        if (placesOpen) drawPlaces(g, whereX, w2, where, mouseX, mouseY);
    }

    boolean placesOpen;

    private long askedDelete;

    private GuidesPage.Card toDelete;

    /** Why it cannot be thrown away (null: it can): only what the player made or captured. */
    private Component deletable(GuidesPage.Card c) {
        if (c.kind() == GuidesPage.Kind.POSTER) return null;
        if (c.kind() == GuidesPage.Kind.WIND && WindPacks.customs().contains(c.id())) return null;
        return Component.translatable("screen.guidingwind.guides.delete_no");
    }

    private void delete() {
        if (page.open == null || deletable(page.open) != null) return;
        page.field = null;
        if (!page.open.equals(toDelete)
                || System.currentTimeMillis() - askedDelete > 3000) { // the first click only asks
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
    private void drawPlaces(GuiGraphics g, int x, int w, List<String> where, int mouseX, int mouseY) {
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        int h = 13, y = page.foot - 2 - WindPacks.PLACES.size() * h;
        int pw = Math.max(
                w,
                WindPacks.PLACES.stream()
                        .mapToInt(pl -> page.font.width(MyWindsScreen.place(pl)) + 12)
                        .max()
                        .orElse(w));
        int px = Math.min(x, page.rx + SplitPage.RW - pw);
        g.fill(px - 2, y - 2, px + pw + 2, page.foot - 1, 0xF0241208);
        List<String> can = allowed(page.open), auto = page.byAutomatic(page.open);
        for (String pl : WindPacks.PLACES) {
            boolean on = where.contains(pl),
                    hover = page.over(mouseX, mouseY, px, y, pw, h - 1),
                    fits = can.contains(pl),
                    picked = auto.contains(pl);
            if (!fits) { // the guide is kept to other places
                g.fill(px, y, px + pw, y + h - 1, 0xFF3A2A1C);
                Component n = MyWindsScreen.place(pl);
                g.drawString(page.font, page.fit(n, pw - 8), px + 5, y + 2, 0xFF7A6A58, false);
                if (hover) page.book.tooltip(List.of(Component.translatable("screen.guidingwind.guides.not_here")));
                y += h;
                continue;
            }
            if (on || picked) { // pressed: chosen here, or picked here by Automatic (a lighter press)
                g.fill(px, y, px + pw, y + h - 1, picked ? 0xFF6E4A2A : BAND);
                g.fill(px, y, px + 2, y + h - 1, picked ? BAND_SOFT : GOLD);
            } else raised(g, px, y, px + pw, y + h - 1, STRIP, hover);
            Component n = MyWindsScreen.place(pl);
            g.drawString(
                    page.font, page.fit(n, pw - 8), px + 5, y + 2, on || picked ? CREAM : hover ? INK_RED : INK, false);
            page.book.hits.add(new Hit(
                    px,
                    y,
                    px + pw,
                    y + h - 1,
                    () -> togglePlace(pl, on),
                    n.getString())); // picked by Automatic: a click makes it chosen
            if (picked && hover)
                page.book.tooltip(List.of(Component.translatable("screen.guidingwind.guides.by_automatic")));
            if (pl.equals(page.here) && hover)
                page.book.tooltip(List.of(Component.translatable("screen.guidingwind.winds.here")));
            y += h;
        }
        g.pose().popPose();
    }

    /** The places this card may lead in: a wind everywhere; a guide where its maker allowed it. */
    private List<String> allowed(GuidesPage.Card c) {
        if (c.kind() == GuidesPage.Kind.WIND) return WindPacks.PLACES;
        return WindPacks.PLACES.stream()
                .filter(pl -> GuideAccess.fits(c.choice(), pl))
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
    private int line(GuiGraphics g, String key, Component label, String value, int y, int mouseX, int mouseY) {
        boolean editing = key.equals(page.field),
                hover = page.over(mouseX, mouseY, page.rx + 2, y, SplitPage.RW - 4, 11);
        g.drawString(page.font, label, page.rx + 4, y + 2, INK_SOFT, false);
        int vx = page.rx + 6 + page.font.width(label), vw = page.rx + SplitPage.RW - 4 - vx;
        if (editing || hover) g.fill(vx - 2, y, page.rx + SplitPage.RW - 3, y + 11, editing ? 0x40FFF3CE : 0x22603C1E);
        String shown = editing ? page.draft + (System.currentTimeMillis() / 400 % 2 == 0 ? "_" : "") : value;
        g.drawString(
                page.font, page.font.plainSubstrByWidth(shown, vw, editing), vx, y + 2, editing ? INK_RED : INK, false);
        page.book.hits.add(new Hit(
                page.rx + 2, y, page.rx + SplitPage.RW - 2, y + 11, () -> page.write(key, value), label.getString()));
        if (hover && key.equals("price"))
            page.book.tooltip(List.of(Component.translatable("screen.guidingwind.guides.price_wip")
                    .withStyle(ChatFormatting.GOLD)));
        return y + 12;
    }

    /** What it holds, written as the other lines: its label, a small picture of the item and its name; a click gives it another. */
    private int held(GuiGraphics g, GuideAccess.Poster p, int y, int mouseX, int mouseY) {
        Component label = Component.translatable("screen.guidingwind.guides.holds");
        boolean hover = page.over(mouseX, mouseY, page.rx + 2, y, SplitPage.RW - 4, 11);
        g.drawString(page.font, label, page.rx + 4, y + 2, INK_SOFT, false);
        int vx = page.rx + 6 + page.font.width(label);
        if (hover) g.fill(vx - 2, y, page.rx + SplitPage.RW - 3, y + 11, 0x22603C1E);
        String what;
        if (p.held().isEmpty())
            what = Component.translatable("screen.guidingwind.guide.nothing").getString();
        else {
            g.pose().pushPose();
            g.pose().translate(vx, y + 1, 0);
            g.pose().scale(0.6f, 0.6f, 1);
            g.renderItem(p.held(), 0, 0);
            g.pose().popPose();
            vx += 12;
            what = p.held().getHoverName().getString();
        }
        g.drawString(
                page.font,
                page.font.plainSubstrByWidth(what, page.rx + SplitPage.RW - 4 - vx),
                vx,
                y + 2,
                p.held().isEmpty() ? INK_SOFT : INK,
                false);
        page.book.hits.add(
                new Hit(page.rx + 2, y, page.rx + SplitPage.RW - 2, y + 11, () -> page.hold(p), label.getString()));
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

    private void lore(GuiGraphics g, GuideAccess.Poster p, int y, int mouseX, int mouseY) {
        boolean editing = "lore".equals(page.field),
                hover = page.over(mouseX, mouseY, page.rx + 2, y, SplitPage.RW - 4, page.bottom - y - 2);
        if (editing || hover)
            g.fill(page.rx + 3, y - 1, page.rx + SplitPage.RW - 3, page.bottom - 2, editing ? 0x40FFF3CE : 0x22603C1E);
        String text = editing
                ? page.draft + (System.currentTimeMillis() / 400 % 2 == 0 ? "_" : "")
                : p.lore().isEmpty()
                        ? Component.translatable("screen.guidingwind.guides.lore_empty")
                                .getString()
                        : p.lore();
        page.text(
                g,
                Component.literal(text),
                page.rx + 5,
                y + 1,
                SplitPage.RW - 10,
                Math.max(1, (page.bottom - y - 3) / 10),
                editing ? INK_RED : p.lore().isEmpty() ? INK_SOFT : INK);
        page.book.hits.add(new Hit(
                page.rx + 2,
                y,
                page.rx + SplitPage.RW - 2,
                page.bottom - 2,
                () -> page.write("lore", p.lore()),
                Component.translatable("screen.guidingwind.guides.lore").getString()));
    }

    private Component story(GuidesPage.Card c) {
        String key = "screen.guidingwind.lore."
                + (c.id().isEmpty() ? "automatic" : c.id().replace(':', '.').replace('/', '.'));
        if (I18n.exists(key)) return Component.translatable(key);
        if (c.kind() == GuidesPage.Kind.OTHER) {
            var id = ResourceLocation.tryParse(c.id());
            var pack = id == null ? null : WindPacks.all().get(id);
            if (pack != null && pack.guide() != null && pack.guide().has("lore"))
                return Component.literal(pack.guide().get("lore").getAsString());
            return Component.translatable("screen.guidingwind.lore.creature", page.name(c));
        }
        return Component.translatable(
                c.kind() == GuidesPage.Kind.NEW
                        ? "screen.guidingwind.guides.new_hint"
                        : "screen.guidingwind.lore.wind");
    }

    /** The places it leads in now; all four: everywhere. */
    private List<String> places(GuidesPage.Card c) {
        List<String> out = new ArrayList<>();
        String global = ClientConfig.GUIDE.get().trim();
        for (String place : WindPacks.PLACES) {
            String chosen = global.isEmpty() ? GuideDef.chosenFor(place) : global;
            String w = WindPacks.chosen(place);
            if (c.kind() != GuidesPage.Kind.WIND
                    ? c.choice().equals(chosen)
                    : chosen.isEmpty()
                            && (c.id().isEmpty()
                                    ? w == null
                                    : w != null && WindSkin.base(w).equals(c.id()))) out.add(place);
        }
        return out;
    }

    void choose(GuidesPage.Card c, List<String> where) {
        ClientConfig.GUIDE.set(""); // one choice for everywhere would hide the others
        for (String place : where) {
            GuideDef.chooseFor(place, c.kind() == GuidesPage.Kind.WIND ? "" : c.choice());
            if (c.kind() == GuidesPage.Kind.WIND) WindPacks.choose(place, c.id().isEmpty() ? null : c.id());
        }
        WindPacks.save();
        ClientConfig.SPEC.save();
        page.book.speak(Component.translatable("screen.guidingwind.guides.chosen", page.name(c))
                .getString());
    }
}
