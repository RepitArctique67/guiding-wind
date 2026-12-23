package com.repit.guidingwind.client.screen;

import static com.repit.guidingwind.client.screen.Ink.*;

import com.repit.guidingwind.client.ClientConfig;
import com.repit.guidingwind.item.BookmarkItem;
import com.repit.guidingwind.item.CompassFeature;
import com.repit.guidingwind.network.InsertBookmarkPayload;
import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.item.crafting.RecipeType;
import net.neoforged.neoforge.network.PacketDistributor;

/** The bookmarks round the book: their order, their edge, how far each has risen, and how one is held and slid elsewhere. */
final class Ribbons {
    private final CompassScreen book;
    private final Minecraft minecraft = Minecraft.getInstance();
    private final Font font = minecraft.font;

    Ribbons(CompassScreen book) {
        this.book = book;
    }

    /** How far each bookmark has risen, in pixels, and when it was last moved. */
    private final Map<String, Float> risen = new HashMap<>();

    private long movedAt;

    /** The chapters and the empty slots, in the order of the book; and what each empty one waits for. */
    final List<CompassScreen.Category> marks = new ArrayList<>();

    final Map<String, CompassFeature> slots = new HashMap<>();

    /** The bookmarks, risen or not; returns the one under the mouse, or -1. */
    int drawRibbons(GuiGraphics graphics, int mouseX, int mouseY) {
        boolean still = !ClientConfig.BOOK_MOTION.get();
        long now = System.currentTimeMillis();
        float step = still ? Bookmark.RISE : Math.min(100, now - movedAt) * Bookmark.RISE / 120f;
        long passed = Math.min(100, now - movedAt);
        movedAt = now;
        book.tip = null;
        int over = book.menu.menuShown || !book.suggested.suggestions.isEmpty() ? -1 : bookmarkAt(mouseX, mouseY);
        if (!marks.containsAll(book.tabs))
            for (CompassScreen.Category c : book.tabs) if (!marks.contains(c)) marks.add(c);
        placeMarks(mouseX, mouseY, passed);
        String open = book.tabs.get(CompassScreen.lastCategory).key();
        for (int n = 0, lift = held == null ? -1 : indexOf(held);
                n < marks.size();
                n++) { // the one held is drawn last, over the others
            int i = lift < 0 ? n : n == marks.size() - 1 ? lift : n < lift ? n : n + 1;
            CompassScreen.Category category = marks.get(i);
            int tab = book.tabs.indexOf(category);
            if (tab < 0 && category != CompassScreen.SETTINGS) continue;
            Component name = book.tabName(category);
            boolean chosen = category.key().equals(open),
                    up =
                            chosen
                                    || i == over
                                    || sliding && category.key().equals(held)
                                    || name.getString().equals(book.focused);
            float at = risen.getOrDefault(category.key(), chosen ? (float) Bookmark.RISE : 0f);
            at = up ? Math.min(Bookmark.RISE, at + step) : Math.max(0, at - step);
            risen.put(category.key(), at);
            int[] ribbon = ribbon(i, at);
            Bookmark.draw(
                    graphics,
                    category.key(),
                    category.icon(),
                    edge(category),
                    ribbon[4],
                    ribbon[5],
                    length(i, at),
                    CompassScreen.SOON.contains(category.key()));
            if (i == over && !sliding) book.tip = List.of(name);
            Bookmark.Edge side = edge(category);
            Runnable act = category == CompassScreen.SETTINGS
                    ? () -> {
                        book.menu.menuShown = true;
                        book.menu.menuFrom = ribbon.clone();
                        book.menu.menuSide = side;
                    }
                    : () -> book.openChapter(tab);
            book.hits.add(new CompassScreen.Hit(ribbon[0], ribbon[1], ribbon[2], ribbon[3], act, name.getString()));
        }
        return over;
    }

    /** A chapter the book does not have yet: a cut in the binding; it shines when its bookmark is in the bag. */
    void drawSlot(GuiGraphics graphics, int i, boolean over) {
        CompassFeature feature = slots.get(marks.get(i).key());
        if (feature == null) return;
        int[] slot = slotRect(i);
        boolean ready = carried(feature),
                lit = ready && (!ClientConfig.BOOK_MOTION.get() || System.currentTimeMillis() / 500 % 2 == 0);
        outline(graphics, slot[0] + 1, slot[1] + 2, slot[2] - 1, slot[3] - 2, over || lit ? 0xFFE0B860 : 0xFF7A643C);
        graphics.fill(slot[0] + 2, slot[1] + 3, slot[2] - 2, slot[3] - 3, 0xFF0C0503);
        Component name = book.tabName(marks.get(i));
        String label = Component.translatable("screen.guidingwind.slot", name).getString();
        book.hits.add(new CompassScreen.Hit(
                slot[0],
                slot[1],
                slot[2],
                slot[3],
                ready
                        ? () -> {
                            CompassScreen.openNext = marks.get(i).key();
                            PacketDistributor.sendToServer(new InsertBookmarkPayload(feature.id()));
                        }
                        : null,
                label));
        if (!over && !label.equals(book.focused)) return;
        List<Component> lines = new ArrayList<>(List.of(Component.literal(label)));
        lines.add(Component.translatable("tooltip.guidingwind.feature." + feature.id())
                .withStyle(ChatFormatting.GRAY));
        if (ready)
            lines.add(Component.translatable("screen.guidingwind.slot.ready").withStyle(ChatFormatting.GOLD));
        else {
            String made = recipes.computeIfAbsent(feature, this::recipe);
            if (!made.isEmpty())
                lines.add(Component.translatable("screen.guidingwind.slot.craft", made)
                        .withStyle(ChatFormatting.GRAY));
            lines.add(Component.translatable("screen.guidingwind.slot.find").withStyle(ChatFormatting.GRAY));
        }
        List<Component> wrapped = new ArrayList<>();
        for (Component c : lines)
            font.getSplitter()
                    .splitLines(c, 190, net.minecraft.network.chat.Style.EMPTY)
                    .forEach(t -> wrapped.add(Component.literal(t.getString()).withStyle(c.getStyle())));
        book.tip = wrapped;
    }

    /** Read once for each while the book is open. */
    private final Map<CompassFeature, String> recipes = new HashMap<>();

    private boolean carried(CompassFeature f) {
        var p = minecraft.player;
        return p != null && p.getInventory().hasAnyMatching(s -> BookmarkItem.chapter(s) == f);
    }

    /** What its bookmark is made of, read from the loaded recipes: a pack may have changed them. */
    private String recipe(CompassFeature feature) {
        if (minecraft.level == null) return "";
        for (var holder : minecraft.level.getRecipeManager().getAllRecipesFor(RecipeType.CRAFTING)) {
            if (BookmarkItem.chapter(holder.value().getResultItem(minecraft.level.registryAccess())) != feature)
                continue;
            Map<String, Integer> count = new LinkedHashMap<>();
            for (var in : holder.value().getIngredients())
                if (in.getItems().length > 0)
                    count.merge(in.getItems()[0].getHoverName().getString(), 1, Integer::sum);
            StringBuilder sb = new StringBuilder();
            count.forEach((n, c) -> sb.append(sb.isEmpty() ? "" : ", ")
                    .append(c > 1 ? c + " " : "")
                    .append(n));
            return sb.toString();
        }
        return "";
    }

    /** The bookmark under the button, since when and from where; it can be moved once {@link #sliding}. */
    String held;

    long heldAt;

    double heldFrom, heldFromY, heldX;

    boolean sliding;

    /** The ribbons in the player's order, each written "key" (at the top) or "key|L", "key|R", "key|B" (another edge). */
    static List<String> savedOrder() {
        List<String> out = new ArrayList<>();
        for (String k : ClientConfig.BOOK_TABS.get().split(","))
            if (!k.isBlank()) out.add(k.trim().split("\\|")[0]);
        return out;
    }

    /** The edge of each ribbon: the top, but the settings at the left, unless moved. */
    private static Map<String, Bookmark.Edge> savedEdges() {
        Map<String, Bookmark.Edge> out = new HashMap<>();
        out.put(CompassScreen.SETTINGS.key(), Bookmark.Edge.LEFT);
        for (String k : ClientConfig.BOOK_TABS.get().split(",")) {
            String[] parts = k.trim().split("\\|");
            if (parts.length == 2)
                out.put(
                        parts[0],
                        switch (parts[1]) {
                            case "L" -> Bookmark.Edge.LEFT;
                            case "R" -> Bookmark.Edge.RIGHT;
                            case "B" -> Bookmark.Edge.BOTTOM;
                            default -> Bookmark.Edge.TOP;
                        });
            else if (parts.length == 1 && parts[0].equals(CompassScreen.SETTINGS.key()))
                out.put(parts[0], Bookmark.Edge.TOP);
        }
        return out;
    }

    private final Map<String, Bookmark.Edge> edges = savedEdges();

    private Bookmark.Edge edge(CompassScreen.Category c) {
        return edges.getOrDefault(c.key(), Bookmark.Edge.TOP);
    }

    /** The chapters in the player's order; one this order does not know stays after the same neighbour as usual. */
    static List<CompassScreen.Category> ordered() {
        List<CompassScreen.Category> out = new ArrayList<>();
        for (String k : savedOrder())
            for (CompassScreen.Category c : CompassScreen.CATEGORIES)
                if (c.key().equals(k) && !out.contains(c)) out.add(c);
        for (int i = 0; i < CompassScreen.CATEGORIES.size(); i++)
            if (!out.contains(CompassScreen.CATEGORIES.get(i)))
                out.add(
                        i == 0 ? 0 : out.indexOf(CompassScreen.CATEGORIES.get(i - 1)) + 1,
                        CompassScreen.CATEGORIES.get(i));
        return out;
    }

    /** Where each ribbon is: the corner of its tip at rest, gliding to its place (also from one edge to another). */
    private final Map<String, float[]> where = new HashMap<>();

    double heldY;

    /** Place along its edge, and how many ribbons share the edge. */
    private int[] rank(int i) {
        Bookmark.Edge edge = edge(marks.get(i));
        int k = 0, n = 0;
        for (int j = 0; j < marks.size(); j++)
            if (edge(marks.get(j)) == edge && !pinned(marks.get(j))) {
                if (j < i) k++;
                n++;
            }
        if (pinned(marks.get(i))) return new int[] {-1, n + 1}; // the settings, at the top of the left edge
        return new int[] {k, n + (pinnedOn(edge) ? 1 : 0)};
    }

    /** The settings ribbon keeps the top of the left edge; the others fill it from the bottom. */
    private boolean pinned(CompassScreen.Category c) {
        return c == CompassScreen.SETTINGS && edge(c) == Bookmark.Edge.LEFT;
    }

    private boolean pinnedOn(Bookmark.Edge e) {
        return e == Bookmark.Edge.LEFT
                && edge(CompassScreen.SETTINGS) == Bookmark.Edge.LEFT
                && marks.contains(CompassScreen.SETTINGS);
    }

    private int stepOn(Bookmark.Edge e, int n) {
        int room = e == Bookmark.Edge.LEFT || e == Bookmark.Edge.RIGHT ? CompassScreen.BH - 32 : CompassScreen.BW - 36;
        return Math.min(Bookmark.W + 2, room / Math.max(1, n));
    }

    /** The corner of the tip at rest of the ribbon with this rank on this edge, from the book's corner. Sides fill upward, the bottom leftward. */
    private float[] spot(Bookmark.Edge edge, int k, int n) {
        int s = stepOn(edge, n);
        if (k < 0) return new float[] {-Bookmark.REST, 16};
        return switch (edge) {
            case TOP -> new float[] {16 + k * s, -Bookmark.REST};
            case BOTTOM -> new float[] {CompassScreen.BW - 16 - Bookmark.W - k * s, CompassScreen.BH + Bookmark.REST};
            case LEFT -> new float[] {-Bookmark.REST, CompassScreen.BH - 16 - Bookmark.W - k * s};
            case RIGHT -> new float[] {CompassScreen.BW + Bookmark.REST, CompassScreen.BH - 16 - Bookmark.W - k * s};
        };
    }

    private void placeMarks(double mouseX, double mouseY, long passed) {
        if (held != null && !sliding && System.currentTimeMillis() - heldAt > 220) sliding = true;
        if (sliding) { // to the nearest edge, between the ribbons already there
            int from = indexOf(held);
            if (from >= 0) {
                double mx = mouseX - book.bx, my = mouseY - book.by;
                Bookmark.Edge edge = Bookmark.Edge.TOP;
                double best = Math.abs(my);
                if (Math.abs(my - CompassScreen.BH) < best) {
                    best = Math.abs(my - CompassScreen.BH);
                    edge = Bookmark.Edge.BOTTOM;
                }
                if (Math.abs(mx) < best) {
                    best = Math.abs(mx);
                    edge = Bookmark.Edge.LEFT;
                }
                if (Math.abs(mx - CompassScreen.BW) < best) edge = Bookmark.Edge.RIGHT;
                CompassScreen.Category category = marks.remove(from);
                List<Integer> on = new ArrayList<>();
                for (int j = 0; j < marks.size(); j++) if (edge(marks.get(j)) == edge) on.add(j);
                int step = stepOn(edge, on.size() + 1);
                double along =
                        switch (edge) {
                            case TOP -> (mx - heldX - 16) / step;
                            case BOTTOM -> (CompassScreen.BW - 16 - Bookmark.W - (mx - heldX)) / step;
                            default -> (CompassScreen.BH - 16 - Bookmark.W - (my - heldY)) / step;
                        };
                int k = Mth.clamp((int) Math.round(along), 0, on.size());
                int to = on.isEmpty() ? marks.size() : k < on.size() ? on.get(k) : on.getLast() + 1;
                marks.add(to, category);
                edges.put(category.key(), edge);
                String open = book.tabs.get(CompassScreen.lastCategory).key();
                book.tabs.sort(Comparator.comparingInt(marks::indexOf));
                for (int i = 0; i < book.tabs.size(); i++)
                    if (book.tabs.get(i).key().equals(open)) CompassScreen.lastCategory = i;
                where.put(held, new float[] {(float) (mx - heldX), (float) (my - heldY)}); // in the hand
            }
        }
        float go = ClientConfig.BOOK_MOTION.get() ? 1 - (float) Math.exp(-passed / 60.0) : 1;
        for (int i = 0; i < marks.size(); i++) {
            String k = marks.get(i).key();
            if (sliding && k.equals(held)) continue;
            int[] r = rank(i);
            float[] want = spot(edge(marks.get(i)), r[0], r[1]), now = where.get(k);
            if (now == null) where.put(k, want.clone());
            else
                for (int a = 0; a < 2; a++)
                    now[a] = Math.abs(want[a] - now[a]) < 0.5f ? want[a] : now[a] + (want[a] - now[a]) * go;
        }
    }

    /** The screen rectangle of a ribbon (risen by {@code rise}), for drawing and for the mouse: x0, y0, x1, y1, and the corner its drawing starts from. */
    int[] ribbon(int i, float rise) {
        float[] spot = where.getOrDefault(marks.get(i).key(), spot(edge(marks.get(i)), rank(i)[0], rank(i)[1]));
        int x = book.bx + Math.round(spot[0]),
                y = book.by + Math.round(spot[1]),
                lift = Math.round(rise),
                step = stepOn(edge(marks.get(i)), rank(i)[1]);
        return switch (edge(marks.get(i))) {
            case TOP -> new int[] {x - 1, y - lift, x - 1 + step, book.by, x, y - lift};
            case BOTTOM -> new int[] {x - 1, book.by + CompassScreen.BH, x - 1 + step, y + lift, x, y + lift};
            case LEFT -> new int[] {x - lift, y - 1, book.bx, y - 1 + step, x - lift, y};
            case RIGHT -> new int[] {book.bx + CompassScreen.BW, y - 1, x + lift, y - 1 + step, x + lift, y};
        };
    }

    /** How long a ribbon is drawn: from its tip to just under the cover. */
    private int length(int i, float rise) {
        float[] p = where.getOrDefault(marks.get(i).key(), new float[2]);
        return switch (edge(marks.get(i))) {
            case TOP -> Math.round(-p[1] + rise) + 4;
            case BOTTOM -> Math.round(p[1] - CompassScreen.BH + rise) + 4;
            case LEFT -> Math.round(-p[0] + rise) + 4;
            case RIGHT -> Math.round(p[0] - CompassScreen.BW + rise) + 4;
        };
    }

    private int indexOf(String key) {
        for (int i = 0; i < marks.size(); i++) if (marks.get(i).key().equals(key)) return i;
        return -1;
    }

    /** Let go: it stays there, or, if it did not move, its chapter opens. */
    void letGo() {
        String k = held;
        boolean moved = sliding;
        held = null;
        sliding = false;
        if (moved) {
            List<String> order = new ArrayList<>();
            for (CompassScreen.Category category : marks)
                order.add(category.key()
                        + switch (edge(category)) {
                            case LEFT -> "|L";
                            case RIGHT -> "|R";
                            case BOTTOM -> "|B";
                            default -> category == CompassScreen.SETTINGS ? "|T" : "";
                        });
            for (CompassScreen.Category c : ordered())
                if (marks.stream().noneMatch(m -> m.key().equals(c.key())))
                    order.add(c.key()); // those that are not shown now
            ClientConfig.BOOK_TABS.set(String.join(",", order));
            ClientConfig.SPEC.save();
            return;
        }
        int i = indexOf(k);
        String name = i < 0 ? "" : book.tabName(marks.get(i)).getString(),
                slot = Component.translatable("screen.guidingwind.slot", name).getString();
        for (CompassScreen.Hit hit : List.copyOf(book.hits))
            if (hit.action() != null && (hit.label().equals(name) || hit.label().equals(slot))) {
                minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.BOOK_PAGE_TURN, 1.0F, 0.6F));
                hit.action().run();
                return;
            }
    }

    private int markX(int i) {
        return ribbon(i, 0)[4];
    }

    int bookmarkAt(double mx, double my) {
        for (int i = marks.size() - 1; i >= 0; i--) {
            boolean has = book.tabs.contains(marks.get(i)) || marks.get(i) == CompassScreen.SETTINGS;
            int[] r = has ? ribbon(i, risen.getOrDefault(marks.get(i).key(), 0f)) : slotRect(i);
            if (mx >= r[0] && mx < r[2] && my >= r[1] && my < r[3]) return i;
        }
        return -1;
    }

    /** The cut in the binding of a chapter not yet in the book. */
    private int[] slotRect(int i) {
        int[] r = ribbon(i, 0);
        return switch (edge(marks.get(i))) {
            case TOP -> new int[] {r[0], book.by - 4, r[2], book.by + 7};
            case BOTTOM -> new int[] {r[0], book.by + CompassScreen.BH - 7, r[2], book.by + CompassScreen.BH + 4};
            case LEFT -> new int[] {book.bx - 4, r[1], book.bx + 7, r[3]};
            case RIGHT -> new int[] {book.bx + CompassScreen.BW - 7, r[1], book.bx + CompassScreen.BW + 4, r[3]};
        };
    }
}
