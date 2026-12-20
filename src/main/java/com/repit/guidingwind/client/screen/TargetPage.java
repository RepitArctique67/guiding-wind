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

/** Structures, biomes or groups: one section per mod, favourites first; an entry opens its 3D view. */
final class TargetPage extends ListPage {
    TargetPage(CompassScreen book, Category chapter) {
        super(book, chapter);
        for (var entry : book.entries) {
            CompassTarget t = entry.target();
            if (!chapter.filter().test(t)) continue;
            Component title = t.displayName();
            String ns = t.id().getNamespace();
            Mod mod = book.mod(ns);
            all.add(new Row(Kind.ENTRY, t, entry.cost(), title, mod.name(), TargetIcons.icon(t),
                    (title.getString() + " " + t.id() + " " + mod.name()).toLowerCase(Locale.ROOT), null, ns, null, -1));
        }
        // Within a mod's section: cheapest hunts first, then by name.
        all.sort(Comparator.comparingInt((Row r) -> r.cost()).thenComparing(r -> r.title().getString()));
    }

    @Override
    void build(String q, List<String> modTokens) {
        unlockRow(CompassScreen.chapterOf(chapter.key()));
        // One section per mod: Minecraft first, then the others by name.
        Map<String, List<Row>> sections = new TreeMap<>(book.modOrder());
        for (Row r : all) {
            if (!q.isEmpty() && !r.haystack().contains(q)) continue;
            if (!modTokens.isEmpty() && modTokens.stream().noneMatch(book.mods.get(r.ns())::matches)) continue;
            sections.computeIfAbsent(r.ns(), k -> new ArrayList<>()).add(r);
        }
        boolean searching = !q.isEmpty() || !modTokens.isEmpty(); // a search shows every match, folded or not
        // Favourites first (right-click a row to add or remove it); they also stay in their mod's section.
        List<Row> favs = new ArrayList<>();
        sections.values().forEach(rows -> rows.forEach(r -> { if (com.repit.guidingwind.client.Favorites.has(r.target())) favs.add(r); }));
        if (!favs.isEmpty()) {
            boolean folded = !searching && CompassScreen.FOLDED_MODS.contains(CompassScreen.FAV_KEY);
            shown.add(new Row(Kind.HEADER, null, 0, Component.translatable("screen.guidingwind.favorites"), String.valueOf(favs.size()),
                    ItemStack.EMPTY, "", null, CompassScreen.FAV_KEY, null, folded ? 1 : 0));
            if (!folded) shown.addAll(favs);
        }
        sections.forEach((ns, rows) -> {
            boolean folded = !searching && CompassScreen.FOLDED_MODS.contains(ns);
            shown.add(new Row(Kind.HEADER, null, 0, Component.literal(book.mods.get(ns).name()), String.valueOf(rows.size()),
                    ItemStack.EMPTY, "", null, ns, null, folded ? 1 : 0));
            if (!folded) shown.addAll(rows);
        });
    }

    private final List<Row> all = new ArrayList<>();
    private final PreviewView view = new PreviewView(this);

    /** The line chosen in each chapter, kept while the game runs. */
    private static final Map<String, CompassTarget> CHOSEN = new HashMap<>();
    private static final int LINE = 18;
    private long clickedAt;

    /** The list is on the left page, the view on the right one. */
    @Override
    void place(int bx, int by) {
        listX = bx + 20;
        listY = by + 50;
        listW = 126;
        listH = 132;
        view.place(bx, by);
    }

    @Override
    void opened() {
        view.show(null); // the line kept for this chapter comes back with its list
        cursor = -1;
    }

    @Override
    int height(Row r) {
        return r.kind() == Kind.ENTRY ? LINE : super.height(r);
    }

    @Override
    void layout() {
        super.layout();
        if (view.row() != null) return;
        CompassTarget t = CHOSEN.get(chapter.key()); // what was looked at last time
        for (Row r : all) if (r.target().equals(t)) view.show(r);
        for (int i = 0; i < shown.size() && cursor < 0 && view.row() != null; i++) if (shown.get(i) == view.row()) cursor = i;
        if (cursor >= 0 && tops[cursor] + LINE > scroll + listH) scroll = Mth.clamp(tops[cursor] - listH / 2.0, 0, maxScroll());
    }

    @Override
    void draw(GuiGraphics g, int mouseX, int mouseY) {
        drawList(g, mouseX, mouseY);
        view.draw(g, mouseX, mouseY);
    }

    /** One line: icon, name, price; the mod is the heading above it. The line shown on the right has a mark of wax. */
    @Override
    void drawEntry(GuiGraphics g, Row r, int ry, boolean hover) {
        int tier = lockedTier(r);
        if (r == view.row()) {
            if (cursor < 0 || shown.get(cursor) != r) g.fill(listX, ry, listX + listW, ry + LINE - 1, 0x3A603C1E);
            g.fill(listX - 3, ry, listX - 1, ry + LINE - 1, WAX);
        } else if (hover) g.fill(listX, ry, listX + listW, ry + LINE - 1, 0x1C603C1E);
        g.renderItem(r.icon(), listX + 1, ry);
        int end = listX + listW - 1;
        if (tier > 0) { // not yet in the book: its tier, after a little padlock
            String n = String.valueOf(tier);
            end -= font.width(n);
            g.drawString(font, n, end, ry + 5, INK_SOFT, false);
            end -= 8;
            outline(g, end + 1, ry + 5, end + 5, ry + 9, INK_SOFT);
            g.fill(end, ry + 8, end + 6, ry + 12, INK_SOFT);
        } else if (r.cost() != 0) {
            boolean can = canPay(r.cost());
            String n = (can ? "" : CROSS) + r.cost();
            end -= font.width(n);
            g.drawString(font, n, end, ry + 5, can ? INK_GREEN : INK_RED, false);
        }
        boolean fav = com.repit.guidingwind.client.Favorites.has(r.target());
        if (fav) {
            g.pose().pushPose();
            g.pose().translate(0, 0, 200); // above the item icon
            g.drawString(font, "\u2605", listX + 11, ry + 9, 0xFFE0B020, true);
            g.pose().popPose();
        }
        int room = end - listX - 24;
        g.drawString(font, fit(r.title(), room), listX + 20, ry + 5, tier > 0 ? INK_SOFT : INK, false);
        if (hover && font.width(r.title()) > room) book.tooltip(List.of(r.title()));
        rule(g, listX + 4, ry + LINE - 1, listW - 8);
    }

    @Override
    String narrate(Row r) {
        return super.narrate(r) + (r.target() != null && com.repit.guidingwind.client.Favorites.has(r.target()) ? ", " + Component.translatable("screen.guidingwind.favorites").getString() : "");
    }

    void favorite(Row r) {
        com.repit.guidingwind.client.Favorites.toggle(r.target());
        refresh();
    }

    private void show(Row r) {
        CHOSEN.put(chapter.key(), r.target());
        view.show(r);
    }

    @Override
    void move(int by) {
        super.move(by);
        if (cursor >= 0 && shown.get(cursor).kind() == Kind.ENTRY) show(shown.get(cursor));
    }

    /** Enter: the first place found is chosen, then one goes there; a heading folds. */
    @Override
    boolean key(int key) {
        if (key != org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER && key != org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER) return super.key(key);
        Row r = cursor >= 0 && cursor < shown.size() ? shown.get(cursor) : null;
        if (r != null && r.kind() == Kind.ENTRY && r == view.row()) view.go();
        else if (r != null) choose(r);
        else for (cursor = 0; cursor < shown.size(); cursor++) if (shown.get(cursor).kind() == Kind.ENTRY) {
            show(shown.get(cursor));
            book.speak(narrate(shown.get(cursor)));
            break;
        }
        if (cursor >= shown.size()) cursor = -1;
        return true;
    }

    @Override
    boolean clicked(double mx, double my, int button) {
        if (button == 1 && inList(mx, my)) { // right-click: favourite
            Row r = rowAt(my);
            if (r == null || r.kind() != Kind.ENTRY) return false;
            favorite(r);
            return true;
        }
        return super.clicked(mx, my, button);
    }

    @Override
    boolean dragged(double mx, double my, double dx, double dy) {
        return super.dragged(mx, my, dx, dy) || view.inList(mx, my) && view.dragged(mx, my, dx, dy);
    }

    @Override
    void scrolled(double mx, double my, double sy) {
        if (view.inList(mx, my)) view.scrolled(mx, my, sy);
        else super.scrolled(mx, my, sy);
    }

    /** A click shows the place on the right; a double click goes there. */
    @Override
    void choose(Row r) {
        if (r.kind() != Kind.ENTRY) { super.choose(r); return; }
        long now = System.currentTimeMillis();
        if (r == view.row() && now - clickedAt < 300) view.go();
        clickedAt = now;
        show(r);
    }
}
