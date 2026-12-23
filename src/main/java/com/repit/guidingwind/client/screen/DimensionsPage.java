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
    static Component name(Dim dimension) {
        if (!dimension.is(Dim.KNOWN)) return Component.translatable("screen.guidingwind.dim.unknown");
        String path = dimension.id().getPath();
        for (String key : new String[] {
            "screen.guidingwind.dim." + dimension.id().toLanguageKey(),
            dimension.id().toLanguageKey("dimension"),
            dimension.id().toLanguageKey("dimension").replace('/', '.')
        }) if (I18n.exists(key)) return Component.translatable(key);
        return Component.literal(CompassTarget.pretty(path));
    }

    @Override
    void build(String query, List<String> modTokens) {
        boolean searching = !query.isEmpty() || !modTokens.isEmpty();
        for (Dim dimension : dims) {
            String id = dimension.id().toString();
            boolean known = dimension.is(Dim.KNOWN), open = known && (searching || OPENED.contains(id));
            if (searching && !known) continue;
            List<Row> in = open ? rows(id) : List.of();
            if (searching) {
                boolean whole = !query.isEmpty()
                        && name(dimension).getString().toLowerCase(Locale.ROOT).contains(query);
                in = in.stream()
                        .filter(r -> (whole || r.haystack().contains(query))
                                && (modTokens.isEmpty() || modTokens.stream().anyMatch(book.mods.get(r.ns())::matches)))
                        .toList();
                if (in.isEmpty()) continue;
            }
            shown.add(new Row(
                    Kind.HEADER,
                    null,
                    0,
                    name(dimension),
                    known ? String.valueOf(searching ? in.size() : dimension.structures() + dimension.biomes()) : "",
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
    private Dim of(Row row) {
        String id = row == null ? here : row.kind() == Kind.HEADER ? row.ns() : row.missionKey();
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
    void choose(Row row) {
        if (row.kind() != Kind.HEADER) {
            super.choose(row);
            return;
        }
        choose(row, true);
        fold(row.ns());
    }

    private void fold(String id) {
        Dim dimension = of(chosen);
        if (dimension == null || !dimension.is(Dim.KNOWN)) return;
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
        Dim dimension = of(chosen);
        if (dimension == null || !dimension.is(Dim.KNOWN)) return "";
        return heading()
                ? book.mod(dimension.id().getNamespace()).name()
                        + (dimension.id().toString().equals(here)
                                ? ", "
                                        + Component.translatable("screen.guidingwind.dim.here")
                                                .getString()
                                : "")
                : name(dimension).getString() + ", " + super.under();
    }

    /** What is written of a dimension is read on bare paper. */
    @Override
    String figureOf() {
        return chosen != null && heading() ? "" : super.figureOf();
    }

    @Override
    void drawView(GuiGraphics graphics, int mouseX, int mouseY) {
        if (!heading()) {
            super.drawView(graphics, mouseX, mouseY);
            return;
        }
        Dim dimension = of(chosen);
        if (dimension == null) return;
        List<Component> say = new ArrayList<>();
        if (!dimension.is(Dim.KNOWN)) say.add(Component.translatable("screen.guidingwind.dim.not_yet"));
        else {
            say.add(Component.translatable("screen.guidingwind.dim.structures", dimension.structures()));
            say.add(Component.translatable("screen.guidingwind.dim.biomes", dimension.biomes()));
            say.add(Component.translatable("screen.guidingwind.dim."
                    + (dimension.is(Dim.CEILING) ? "ceiling" : dimension.is(Dim.SKY) ? "sky" : "dark")));
            if (dimension.is(Dim.STILL)) say.add(Component.translatable("screen.guidingwind.dim.still"));
            if (dimension.is(Dim.HOT)) say.add(Component.translatable("screen.guidingwind.dim.hot"));
            if (!dimension.is(Dim.BED)) say.add(Component.translatable("screen.guidingwind.dim.bed"));
            say.add(Component.translatable("screen.guidingwind.dim.height", dimension.bottom(), dimension.top()));
        }
        ItemStack ground = new ItemStack(BuiltInRegistries.ITEM.get(dimension.ground()));
        int y = top + 5;
        if (!ground.isEmpty()) {
            drawIcon(graphics, ground, rx + RW / 2, y + 14);
            y += 32;
        }
        for (Component c : say)
            if (y + 10 < bottom - 4)
                y += text(graphics, c, rx + 7, y, RW - 14, Math.max(1, (bottom - 6 - y) / 10), INK) + 1;
    }

    /** One has to be there to follow the wind. */
    @Override
    Component hindrance() {
        Dim dimension = of(chosen);
        if (heading())
            return dimension == null || !dimension.is(Dim.KNOWN)
                    ? Component.translatable("screen.guidingwind.dim.not_yet")
                    : null;
        return dimension != null && !dimension.id().toString().equals(here)
                ? Component.translatable("screen.guidingwind.dim.away", name(dimension))
                : super.hindrance();
    }

    @Override
    String goKey() {
        if (!heading()) return super.goKey();
        Dim dimension = of(chosen);
        return dimension == null || !dimension.is(Dim.KNOWN)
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
