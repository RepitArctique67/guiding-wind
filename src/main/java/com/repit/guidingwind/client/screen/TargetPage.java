package com.repit.guidingwind.client.screen;

import static com.repit.guidingwind.client.screen.Ink.*;

import com.repit.guidingwind.client.Favorites;
import com.repit.guidingwind.client.screen.CompassScreen.*;
import com.repit.guidingwind.network.*;
import com.repit.guidingwind.target.CompassTarget;
import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.*;
import net.minecraft.world.item.*;
import net.neoforged.neoforge.network.PacketDistributor;

/** Structures, biomes or groups (and, in {@link DimensionsPage}, the places of a dimension): one section per mod, favourites first; an entry opens its 3D view. */
class TargetPage extends SplitPage {
    TargetPage(CompassScreen book, Category chapter) {
        super(book, chapter);
        for (var entry : book.entries) if (chapter.filter().test(entry.target())) all.add(row(entry, null));
        // Within a mod's section: cheapest hunts first, then by name.
        all.sort(CHEAP);
    }

    static final Comparator<Row> CHEAP = Comparator.comparingInt((Row r) -> r.cost())
            .thenComparing(r -> r.title().getString());

    /** The line of a place; {@code key}: the dimension it is in, on the page that has several. */
    final Row row(OpenCompassPayload.Entry entry, String key) {
        CompassTarget t = entry.target();
        Component title = t.displayName();
        String ns = t.id().getNamespace();
        Mod mod = book.mod(ns);
        return new Row(
                Kind.ENTRY,
                t,
                entry.cost(),
                title,
                mod.name(),
                TargetIcons.icon(t),
                (title.getString() + " " + t.id() + " "
                                + t.id().getPath().replace('_', ' ').replace('/', ' ') + " " + mod.name())
                        .toLowerCase(Locale.ROOT),
                null,
                ns,
                key,
                -1);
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
        sections.values()
                .forEach(rows -> rows.forEach(r -> {
                    if (Favorites.has(r.target())) favs.add(r);
                }));
        if (!favs.isEmpty()) {
            boolean folded = !searching && CompassScreen.FOLDED_MODS.contains(CompassScreen.FAV_KEY);
            shown.add(new Row(
                    Kind.HEADER,
                    null,
                    0,
                    Component.translatable("screen.guidingwind.favorites"),
                    String.valueOf(favs.size()),
                    ItemStack.EMPTY,
                    "",
                    null,
                    CompassScreen.FAV_KEY,
                    null,
                    folded ? 1 : 0));
            if (!folded) shown.addAll(favs);
        }
        sections.forEach((ns, rows) -> {
            boolean folded = !searching && sections.size() > 1 && !OPENED.contains(chapter.key() + "/" + ns);
            shown.add(new Row(
                    Kind.HEADER,
                    null,
                    0,
                    Component.literal(book.mods.get(ns).name()),
                    String.valueOf(rows.size()),
                    ItemStack.EMPTY,
                    "",
                    null,
                    ns,
                    null,
                    folded ? 1 : 0));
            if (!folded) shown.addAll(rows);
        });
    }

    /** Mods are closed until one opens them: a short list of names, easy to take in. Kept while the game runs, chapter by chapter; a mod alone stays open. */
    private static final Set<String> OPENED = new HashSet<>();

    @Override
    void choose(Row r) {
        if (r.kind() != Kind.HEADER || r.ns().equals(CompassScreen.FAV_KEY)) {
            super.choose(r);
            return;
        }
        String key = chapter.key() + "/" + r.ns();
        if (!OPENED.remove(key)) OPENED.add(key);
        refresh();
    }

    private final List<Row> all = new ArrayList<>();

    final PreviewView view = new PreviewView(this);

    @Override
    void changed() {
        view.show(chosen == null ? null : chosen.target());
    }

    @Override
    int nameEnd() {
        return 16;
    }

    @Override
    void drawName(GuiGraphics g, int mouseX, int mouseY) {
        super.drawName(g, mouseX, mouseY);
        if (chosen.target() == null) return;
        Row r = chosen; // a star keeps it at the top of the list
        boolean fav = Favorites.has(r.target()), overStar = over(mouseX, mouseY, rx + RW - 14, ry - 3, 16, 16);
        star(g, rx + RW - 12, ry + 1, fav ? GOLD : overStar ? CREAM : BAND_SOFT);
        Component label = Component.translatable(
                fav ? "screen.guidingwind.favorites.remove" : "screen.guidingwind.favorites.add");
        if (overStar)
            book.tooltip(List.of(
                    label,
                    Component.translatable("screen.guidingwind.favorites.hint").withStyle(ChatFormatting.GRAY)));
        book.hits.add(new Hit(rx + RW - 14, ry - 3, rx + RW + 2, ry + 13, () -> favorite(r), label.getString()));
    }

    @Override
    void drawView(GuiGraphics g, int mouseX, int mouseY) {
        view.draw(g, top, bottom, mouseX, mouseY);
    }

    @Override
    void leave() {
        PacketDistributor.sendToServer(new SelectTargetPayload(chosen.target()));
    }

    @Override
    String narrate(Row r) {
        return super.narrate(r)
                + (r.target() != null && Favorites.has(r.target())
                        ? ", "
                                + Component.translatable("screen.guidingwind.favorites")
                                        .getString()
                        : "");
    }

    private void favorite(Row r) {
        Favorites.toggle(r.target());
        refresh();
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
    void dragView(double dx, double dy) {
        view.turn(dx, dy);
    }

    @Override
    void zoomView(double sy) {
        view.zoom(sy);
    }
}
