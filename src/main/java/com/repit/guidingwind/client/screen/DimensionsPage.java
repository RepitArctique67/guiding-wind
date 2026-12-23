package com.repit.guidingwind.client.screen;

import static com.repit.guidingwind.client.screen.Ink.*;

import com.repit.guidingwind.client.Favorites;
import com.repit.guidingwind.client.screen.CompassScreen.*;
import com.repit.guidingwind.network.OpenCompassPayload.Dim;
import com.repit.guidingwind.target.CompassTarget;
import java.util.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** Every dimension of the game, whatever mod it comes from: one section each, with its places; its heading opens a page about it. */
final class DimensionsPage extends TargetPage {
    private static final String OVERWORLD = "minecraft:overworld";
    /** Sections open, kept while the game runs; the dimension one is in opens by itself on arrival. */
    private static final Set<String> OPENED = new HashSet<>();

    private static String home = "";

    private final String here;
    private final List<Dim> dims;
    private final Map<String, List<Row>> rows = new HashMap<>();

    DimensionsPage(CompassScreen book, Category chapter) {
        super(book, chapter);
        here = minecraft.level == null
                ? ""
                : minecraft.level.dimension().location().toString();
        if (!here.equals(home) && !here.equals(OVERWORLD)) OPENED.add(here); // the Overworld has its own chapters
        home = here;
        dims = new ArrayList<>(book.extra.dimensions());
        dims.sort(Comparator.comparing((Dim d) -> !d.id().toString().equals(here))
                .thenComparing(d -> !d.is(Dim.KNOWN))
                .thenComparing(d -> !d.id().getNamespace().equals("minecraft"))
                .thenComparing(d -> name(d).getString()));
    }

    /** The mod's own name for it, else its id made readable. */
    static Component name(Dim d) {
        if (!d.is(Dim.KNOWN)) return Component.translatable("screen.guidingwind.dim.unknown");
        String path = d.id().getPath();
        for (String key : new String[] {
            "screen.guidingwind.dim." + d.id().toLanguageKey(),
            d.id().toLanguageKey("dimension"),
            d.id().toLanguageKey("dimension").replace('/', '.')
        }) if (I18n.exists(key)) return Component.translatable(key);
        return Component.literal(CompassTarget.pretty(path));
    }

    @Override
    void build(String q, List<String> modTokens) {
        boolean searching = !q.isEmpty() || !modTokens.isEmpty();
        for (Dim d : dims) {
            String id = d.id().toString();
            boolean known = d.is(Dim.KNOWN), open = known && (searching || OPENED.contains(id));
            if (searching && !known) continue;
            List<Row> in = open ? rows(id) : List.of();
            if (searching) {
                boolean whole = !q.isEmpty()
                        && name(d).getString().toLowerCase(Locale.ROOT).contains(q);
                in = in.stream()
                        .filter(r -> (whole || r.haystack().contains(q))
                                && (modTokens.isEmpty() || modTokens.stream().anyMatch(book.mods.get(r.ns())::matches)))
                        .toList();
                if (in.isEmpty()) continue;
            }
            shown.add(new Row(
                    Kind.HEADER,
                    null,
                    0,
                    name(d),
                    known ? String.valueOf(searching ? in.size() : d.structures() + d.biomes()) : "",
                    ItemStack.EMPTY,
                    "",
                    null,
                    id,
                    null,
                    open ? 0 : 1));
            in.stream()
                    .sorted(Comparator.comparing((Row r) -> !Favorites.has(r.target())))
                    .forEach(shown::add);
        }
    }

    /** Its places, structures first; asked of the server the first time. */
    private List<Row> rows(String id) {
        List<Row> known = rows.get(id);
        if (known != null) return known;
        var places = book.placesOf(ResourceLocation.parse(id), id.equals(here));
        if (places == null) return List.of();
        List<Row> out = new ArrayList<>();
        for (var e : places) out.add(row(e, id));
        out.sort(Comparator.comparing((Row r) -> r.target().kind()).thenComparing(CHEAP));
        rows.put(id, out);
        return out;
    }

    /** The dimension of a line, its heading's or its place's. */
    private Dim of(Row r) {
        String id = r == null ? here : r.kind() == Kind.HEADER ? r.ns() : r.missionKey();
        for (Dim d : dims) if (d.id().toString().equals(id)) return d;
        return null;
    }

    /** The page takes the colours of the dimension looked at; at home it is plain paper. */
    @Override
    Dim mood() {
        Dim d = of(chosen);
        return d == null || !d.is(Dim.KNOWN) || d.id().toString().equals(OVERWORLD) ? null : d;
    }

    private boolean heading() {
        return chosen.kind() == Kind.HEADER;
    }

    // ---- the list

    @Override
    boolean shows(Row r) {
        return r.kind() == Kind.HEADER || super.shows(r);
    }

    /** A heading is opened or closed, and shown on the right. */
    @Override
    void choose(Row r) {
        if (r.kind() != Kind.HEADER) {
            super.choose(r);
            return;
        }
        choose(r, true);
        fold(r.ns());
    }

    private void fold(String id) {
        Dim d = of(chosen);
        if (d == null || !d.is(Dim.KNOWN)) return;
        if (!OPENED.remove(id)) OPENED.add(id);
        refresh();
    }

    @Override
    void drawHeader(GuiGraphics g, Row r, int ry, boolean hover) {
        super.drawHeader(g, r, ry, hover);
        if (chosen != null && same(r, chosen)) g.fill(listX - 3, ry, listX - 1, ry + height(r) - 2, GOLD);
    }

    // ---- the view

    @Override
    int nameEnd() {
        return heading() ? 0 : super.nameEnd();
    }

    @Override
    String under() {
        Dim d = of(chosen);
        if (d == null || !d.is(Dim.KNOWN)) return "";
        return heading()
                ? book.mod(d.id().getNamespace()).name()
                        + (d.id().toString().equals(here)
                                ? ", "
                                        + Component.translatable("screen.guidingwind.dim.here")
                                                .getString()
                                : "")
                : name(d).getString() + ", " + super.under();
    }

    /** What is written of a dimension is read on bare paper. */
    @Override
    String figureOf() {
        return chosen != null && heading() ? "" : super.figureOf();
    }

    @Override
    void drawView(GuiGraphics g, int mouseX, int mouseY) {
        if (!heading()) {
            super.drawView(g, mouseX, mouseY);
            return;
        }
        Dim d = of(chosen);
        if (d == null) return;
        List<Component> say = new ArrayList<>();
        if (!d.is(Dim.KNOWN)) say.add(Component.translatable("screen.guidingwind.dim.not_yet"));
        else {
            say.add(Component.translatable("screen.guidingwind.dim.structures", d.structures()));
            say.add(Component.translatable("screen.guidingwind.dim.biomes", d.biomes()));
            say.add(Component.translatable(
                    "screen.guidingwind.dim." + (d.is(Dim.CEILING) ? "ceiling" : d.is(Dim.SKY) ? "sky" : "dark")));
            if (d.is(Dim.STILL)) say.add(Component.translatable("screen.guidingwind.dim.still"));
            if (d.is(Dim.HOT)) say.add(Component.translatable("screen.guidingwind.dim.hot"));
            if (!d.is(Dim.BED)) say.add(Component.translatable("screen.guidingwind.dim.bed"));
            say.add(Component.translatable("screen.guidingwind.dim.height", d.bottom(), d.top()));
        }
        ItemStack ground = new ItemStack(BuiltInRegistries.ITEM.get(d.ground()));
        int y = top + 5;
        if (!ground.isEmpty()) {
            drawIcon(g, ground, rx + RW / 2, y + 14);
            y += 32;
        }
        for (Component c : say)
            if (y + 10 < bottom - 4) y += text(g, c, rx + 7, y, RW - 14, Math.max(1, (bottom - 6 - y) / 10), INK) + 1;
    }

    /** One has to be there to follow the wind. */
    @Override
    Component hindrance() {
        Dim d = of(chosen);
        if (heading())
            return d == null || !d.is(Dim.KNOWN) ? Component.translatable("screen.guidingwind.dim.not_yet") : null;
        return d != null && !d.id().toString().equals(here)
                ? Component.translatable("screen.guidingwind.dim.away", name(d))
                : super.hindrance();
    }

    @Override
    String goKey() {
        if (!heading()) return super.goKey();
        Dim d = of(chosen);
        return d == null || !d.is(Dim.KNOWN)
                ? "screen.guidingwind.dim.unknown"
                : OPENED.contains(chosen.ns()) ? "screen.guidingwind.dim.close" : "screen.guidingwind.dim.open";
    }

    @Override
    boolean acts() {
        if (!heading()) return false;
        fold(chosen.ns());
        return true;
    }
}
