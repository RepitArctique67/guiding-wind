package com.repit.guidingwind.client.screen;

import static com.repit.guidingwind.client.screen.Ink.*;

import com.mojang.math.Axis;
import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.client.ClientConfig;
import com.repit.guidingwind.client.GuideAccess;
import com.repit.guidingwind.client.GuideDef;
import com.repit.guidingwind.client.GuideScreen;
import com.repit.guidingwind.client.MobGuide;
import com.repit.guidingwind.client.SafeDraw;
import com.repit.guidingwind.client.WindGuide;
import com.repit.guidingwind.client.screen.CompassScreen.*;
import com.repit.guidingwind.client.wind.IdPickerScreen;
import com.repit.guidingwind.client.wind.MyWindsScreen;
import com.repit.guidingwind.client.wind.ParticleBrowserScreen;
import com.repit.guidingwind.client.wind.PickWindScreen;
import com.repit.guidingwind.client.wind.WindFolder;
import com.repit.guidingwind.client.wind.WindPacks;
import com.repit.guidingwind.client.wind.WindPreview3D;
import com.repit.guidingwind.client.wind.WindRules;
import com.repit.guidingwind.client.wind.WindSkin;
import com.repit.guidingwind.client.wind.WindWorkshopScreen;
import com.repit.guidingwind.network.*;
import com.repit.guidingwind.network.GuideEditPayload;
import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.*;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.*;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;

/**
 * Who shows the way, as posters pinned on a board: one board for the winds, one for the creatures, a switch above them.
 * On the creature board, the posters of the player (made in creative, or captured), the creatures free for all and the
 * packs' guides. A click opens it on the right page: its model, and what the player gave it (name, price, story, an item
 * to hold, its settings). Held long, a poster comes off the board; dropped on the parcel bar, it is packaged into an item.
 */
final class GuidesPage extends SplitPage {
    private enum Kind {
        WIND,
        POSTER,
        OTHER,
        NEW
    }

    /** A poster on the board: a wind style ("" is automatic), a player's poster (its key), another creature, or "+". */
    private record Card(Kind kind, String id) {
        String choice() {
            return kind == Kind.POSTER ? GuideAccess.POSTER + id : id;
        }
    }

    private static boolean creatures, sorted;
    /** The card shown on the right, for each board. */
    private static final Map<Boolean, String> SHOWN = new HashMap<>();

    private static final int PW = 56, PH = 60;
    /** The creatures' posters, two on a row, at the size of their paper; the winds', three on a row, smaller. */
    private float scale() {
        return creatures ? 1f : 0.68f;
    }

    private int cw() {
        return Math.round(PW * scale());
    }

    private int ch() {
        return Math.round(PH * scale());
    }

    private static final ResourceLocation POSTER = GuidingWind.id("textures/gui/poster.png");

    private final List<Card> cards = new ArrayList<>();
    private final String here;
    private Card open;
    private double boardScroll;
    /** A poster pressed, and since when; dragged off the board once held. */
    private Card pressed;

    private long pressedAt;
    private double pressX, pressY, mouseX, mouseY;
    private boolean dragging, askedNew;
    private int known = -1;
    /** The field being written: name, price, lore; null: none. */
    private String field;

    private StringBuilder draft;
    private final Map<String, LivingEntity> bodies = new HashMap<>();

    GuidesPage(CompassScreen book, Category chapter) {
        super(book, chapter);
        here = minecraft.level == null ? "outdoor" : WindGuide.place(minecraft.level);
    }

    @Override
    void place(int bx, int by) {
        super.place(bx, by);
        listY = by + 36; // where the search line is on the other pages: the board gets its room
        listH = 146;
    }

    @Override
    boolean searchable() {
        return false;
    }

    // ---- the boards

    private void fill(String q) {
        cards.clear();
        boolean creative = GuideAccess.creative();
        if (!creatures) {
            List<String> winds = new ArrayList<>(List.of(""));
            for (String s : PickWindScreen.WINDS) if (!WindPacks.former(s)) winds.add(s);
            winds.addAll(WindPacks.customs());
            for (String s : winds)
                if (s.isEmpty() || !WindRules.banned(WindSkin.draw(s))) cards.add(new Card(Kind.WIND, s));
        } else {
            for (var p : GuideAccess.posters()) cards.add(new Card(Kind.POSTER, p.key()));
            Set<String> others = new LinkedHashSet<>(GuideAccess.free());
            WindPacks.all().values().stream()
                    .filter(d -> d.guide() != null && !WindFolder.ownGuide(d.id().toString()))
                    .forEach(d -> others.add(d.id().toString()));
            for (String id : others)
                if (GuideDef.of(id) != null && !GuideAccess.owned().contains(id)) cards.add(new Card(Kind.OTHER, id));
        }
        if (!q.isEmpty())
            cards.removeIf(c -> !name(c).getString().toLowerCase(Locale.ROOT).contains(q) && !c.id().contains(q));
        List<String> order = List.of(ClientConfig.GUIDE_ORDER.get().split(";"));
        cards.sort(Comparator.comparingInt((Card c) -> {
            int i = order.indexOf(favKey(c));
            return i < 0 ? Integer.MAX_VALUE : i;
        })); // as the player moved them
        if (sorted) cards.sort(Comparator.comparingInt((Card c) -> -price(c)).thenComparing(c -> name(c).getString()));
        cards.sort(Comparator.comparing(
                (Card c) -> !favourite(c))); // stable: the starred ones first, each part in its order
        if (creative && q.isEmpty()) cards.add(new Card(Kind.NEW, "")); // a new guide, or a new wind
    }

    @Override
    void build(String q, List<String> modTokens) {
        fill(q);
        String keep = SHOWN.get(creatures);
        open = null;
        for (Card c : cards) if (c.kind() != Kind.NEW && c.id().equals(keep)) open = c;
        boardScroll = Mth.clamp(boardScroll, 0, maxBoard());
    }

    private void board(boolean c) {
        if (creatures == c) return;
        keep(); // what was being written goes to its poster
        creatures = c;
        boardScroll = 0;
        refresh();
    }

    private void show(Card c) {
        if (!c.equals(open)) keep(); // what was being written goes to its poster
        placesOpen = false;
        open = c;
        SHOWN.put(creatures, c.id());
        book.speak(name(c).getString());
    }

    private GuideAccess.Poster poster(Card c) {
        return c != null && c.kind() == Kind.POSTER ? GuideAccess.poster(c.choice()) : null;
    }

    private Component name(Card c) {
        return switch (c.kind()) {
            case WIND -> c.id().isEmpty()
                    ? Component.translatable("screen.guidingwind.automatic_short")
                    : WindPacks.name(WindSkin.draw(c.id()));
            case NEW -> Component.translatable(
                    creatures ? "screen.guidingwind.guides.new" : "screen.guidingwind.pick_wind.new");
            default -> GuideDef.name(c.choice());
        };
    }

    /** Its key among the favourites: winds and guides apart. */
    private static String favKey(Card c) {
        return (c.kind() == Kind.WIND ? "wind:" : "") + c.choice();
    }

    private static List<String> favourites() {
        String s = ClientConfig.GUIDE_FAVOURITES.get();
        return s.isBlank() ? List.of() : List.of(s.split(";"));
    }

    private boolean favourite(Card c) {
        return c.kind() != Kind.NEW && favourites().contains(favKey(c));
    }

    private void star(Card c) {
        if (c.kind() == Kind.NEW) return;
        List<String> l = new ArrayList<>(favourites());
        if (!l.remove(favKey(c))) l.add(favKey(c));
        ClientConfig.GUIDE_FAVOURITES.set(String.join(";", l));
        ClientConfig.SPEC.save();
        refresh();
    }

    /** Dropped on another poster: they change places. The starred ones stay first: two of them swap, or two of the others. */
    private void swap(Card a, Card b) {
        if (favourite(a) != favourite(b)) {
            book.speak(
                    Component.translatable("screen.guidingwind.guides.swap_no").getString());
            return;
        }
        List<Card> now = new ArrayList<>(cards);
        now.removeIf(c -> c.kind() == Kind.NEW);
        int i = now.indexOf(a), j = now.indexOf(b);
        if (i < 0 || j < 0) return;
        now.set(i, b);
        now.set(j, a);
        List<String> keys = new ArrayList<>();
        for (Card c : now) keys.add(favKey(c));
        for (String k : ClientConfig.GUIDE_ORDER.get().split(";"))
            if (!k.isBlank() && !keys.contains(k)) keys.add(k); // the other board's
        ClientConfig.GUIDE_ORDER.set(String.join(";", keys));
        sorted = false; // the player's own order is shown
        ClientConfig.SPEC.save();
        refresh();
    }

    private int price(Card c) {
        var p = poster(c);
        return p == null ? 0 : p.price();
    }

    private int boardTop() {
        return listY + 13;
    }

    private int boardBottom() {
        return listY + listH - (creatures ? 16 : 0);
    }

    private int maxBoard() {
        if (cards.isEmpty()) return 0;
        int[] last = place(cards.size() - 1);
        return Math.max(0, last[1] + ch() + 6 - (boardBottom() - boardTop()));
    }

    /** Where the i-th poster hangs, from the top left of the board: the creatures two by two, a little off and tilted as pinned by hand (the same each time); the winds three by three, straight. */
    private int[] place(int i) {
        if (!creatures) {
            int gap = (listW - 3 * cw()) / 4;
            return new int[] {gap + i % 3 * (cw() + gap), 4 + i / 3 * (ch() + 4), 0};
        }
        int h = cards.get(i).id().hashCode() * 31 + i;
        return new int[] {
            2 + i % 2 * 62 + Math.floorMod(h, 3) - 1,
            2 + i / 2 * 64 + Math.floorMod(h >> 4, 3) - 1,
            Math.floorMod(h >> 8, 7) - 3
        }; // in line, only tilted
    }

    private int[] at(int i) {
        int[] p = place(i);
        return new int[] {listX + p[0], boardTop() + p[1] - (int) boardScroll, p[2]};
    }

    private int cardAt(double mx, double my) {
        if (my < boardTop() || my > boardBottom()) return -1;
        for (int i = cards.size() - 1; i >= 0; i--) { // the one on top first
            int[] p = at(i);
            if (mx >= p[0] && mx < p[0] + cw() && my >= p[1] && my < p[1] + ch()) return i;
        }
        return -1;
    }

    /** The bar where a poster dropped is packaged. */
    private boolean onBar(double mx, double my) {
        return creatures && mx >= listX - 2 && mx < listX + listW + 2 && my >= boardBottom() + 2 && my < listY + listH;
    }

    // ---- drawing

    @Override
    void draw(GuiGraphics g, int mouseX, int mouseY) {
        this.mouseX = mouseX;
        this.mouseY = mouseY;
        if (askedNew
                && GuideAccess.posters().size() > known
                && !GuideAccess.posters().isEmpty()) { // the new poster came: open it
            askedNew = false;
            refresh();
            for (Card c : cards)
                if (c.kind() == Kind.POSTER
                        && c.id().equals(GuideAccess.posters().getLast().key())) show(c);
        }
        if (creatures
                && cards.stream().filter(c -> c.kind() == Kind.POSTER).count()
                        != GuideAccess.posters().size()) refresh(); // packaged, captured, back
        if (open != null && open.kind() == Kind.POSTER && poster(open) == null) open = null;
        if (field != null && poster(open) == null) field = null; // nothing to write on any more: the keys answer again
        if (pressed != null
                && !dragging
                && (System.currentTimeMillis() - pressedAt > 300 || Math.hypot(mouseX - pressX, mouseY - pressY) > 5)
                && pressed.kind() != Kind.NEW) dragging = true;
        drawBoard(g, mouseX, mouseY);
        drawPage(g, mouseX, mouseY);
    }

    private void drawBoard(GuiGraphics g, int mouseX, int mouseY) {
        int x = listX;
        x = tab(
                g,
                x,
                Component.translatable("screen.guidingwind.pick_wind.winds"),
                !creatures,
                mouseX,
                mouseY,
                () -> board(false));
        tab(
                g,
                x + 8,
                Component.translatable("screen.guidingwind.pick_wind.creatures"),
                creatures,
                mouseX,
                mouseY,
                () -> board(true));
        Leading.small(
                this,
                g,
                listX + listW - 13,
                listY - 2,
                SORT,
                sorted ? "screen.guidingwind.guides.sorted" : "screen.guidingwind.guides.sort",
                mouseX,
                mouseY,
                () -> {
                    sorted = !sorted;
                    refresh();
                });
        // The cork of the board, then the posters.
        g.fill(listX - 3, boardTop() - 1, listX + listW + 3, boardBottom() + 1, 0x55301C0E);
        g.enableScissor(listX - 3, boardTop(), listX + listW + 3, boardBottom());
        for (int i = 0; i < cards.size(); i++) {
            Card c = cards.get(i);
            if (dragging && c == pressed) continue;
            int[] p = at(i);
            if (p[1] + PH < boardTop() || p[1] > boardBottom()) continue;
            drawPoster(g, c, p[0], p[1], p[2], c == open, i == cardAt(mouseX, mouseY) && !book.menuOpen());
        }
        g.disableScissor();
        if (maxBoard() > 0) { // the thread of the scroll, as on the lists
            int sx = listX + listW + 4,
                    kh =
                            Math.max(
                                    10,
                                    (boardBottom() - boardTop())
                                            * (boardBottom() - boardTop())
                                            / (boardBottom() - boardTop() + maxBoard()));
            int ky = boardTop() + (int) ((boardBottom() - boardTop() - kh) * (boardScroll / maxBoard()));
            g.fill(sx - 1, boardTop(), sx + 2, boardBottom(), 0x66301C0E);
            g.fill(sx - 1, ky, sx + 2, ky + kh, 0xFFB08A48);
        }
        if (creatures) { // the parcel bar
            boolean over = dragging && onBar(mouseX, mouseY);
            int y = boardBottom() + 3;
            if (dragging) raised(g, listX - 2, y, listX + listW + 2, listY + listH, STRIP, over);
            else sheet(g, listX - 2, y, listX + listW + 2, listY + listH);
            Component t = Component.translatable(
                    dragging
                            ? pressed.kind() == Kind.POSTER
                                    ? "screen.guidingwind.guides.drop"
                                    : "screen.guidingwind.guides.drop_swap"
                            : "screen.guidingwind.guides.bar");
            g.pose().pushPose(); // small, so that it is read whole
            g.pose().translate(listX + listW / 2f, y + 4, 0);
            g.pose().scale(0.75f, 0.75f, 1);
            String s = font.plainSubstrByWidth(t.getString(), (int) ((listW - 4) / 0.75f));
            g.drawString(font, s, -font.width(s) / 2, 0, over ? INK_RED : dragging ? INK : INK_SOFT, false);
            g.pose().popPose();
        }
        if (dragging && pressed != null) { // the poster in hand, a little tilted
            g.pose().pushPose();
            g.pose().translate(0, 0, 300);
            drawPoster(g, pressed, mouseX - cw() / 2, mouseY - 6, 6, false, true);
            g.pose().popPose();
        }
    }

    /** A word to click, underlined in red when it is the board shown. */
    private int tab(GuiGraphics g, int x, Component name, boolean on, int mouseX, int mouseY, Runnable action) {
        int w = font.width(name);
        boolean hover = over(mouseX, mouseY, x - 2, listY - 1, w + 4, 11);
        g.drawString(font, name, x, listY + 1, on ? INK_RED : hover ? INK : INK_SOFT, false);
        if (on) g.fill(x, listY + 10, x + w, listY + 11, INK_RED);
        book.hits.add(new Hit(x - 2, listY - 1, x + w + 2, listY + 11, on ? null : action, name.getString()));
        return x + w;
    }

    private static final String[] SORT = {"#######", ".......", "#####..", ".......", "###....", ".......", "#......"};

    private void drawPoster(GuiGraphics g, Card c, int x, int y, int tilt, boolean chosen, boolean hover) {
        g.pose().pushPose();
        float S = scale();
        g.pose().translate(x + cw() / 2f, y + 3, 0);
        g.pose().mulPose(Axis.ZP.rotationDegrees(tilt)); // around the pin
        g.pose().scale(S, S, 1);
        g.pose().translate(-PW / 2f, -4, 0);
        if (hover || chosen) g.fill(-1, 2, PW + 1, PH + 1, chosen ? GOLD : 0x80FFF3CE);
        g.blit(POSTER, -4, -3, 0, 0, 64, 64, 64, 64);
        int ix = 6, iy = 9, iw = PW - 12, ih = PH - 24;
        if (c.kind() == Kind.NEW) {
            int cx = PW / 2, cy = iy + ih / 2;
            g.fill(cx - 8, cy - 1, cx + 9, cy + 2, INK);
            g.fill(cx - 1, cy - 8, cx + 2, cy + 9, INK);
        } else if (c.kind() != Kind.WIND) { // the creature stays on its paper: what would pass its edges is cut
            g.enableScissor(
                    x + Math.round(4 * S),
                    y + Math.round(5 * S),
                    x + Math.round((PW - 4) * S),
                    y + Math.round((PH - 15) * S));
            body(g, c, PW / 2, iy + ih - 2, ih - 4, iw);
            g.disableScissor();
        }
        if (favourite(c)) g.drawString(font, "\u2605", PW - 13, 6, 0xFFE0B020, true);
        String n = name(c).getString();
        g.pose().pushPose();
        g.pose().translate(PW / 2f, PH - 14, 0);
        g.pose().scale(0.9f, 0.9f, 1);
        String cut = font.plainSubstrByWidth(n, (int) ((PW - 6) / 0.9f));
        g.drawString(font, cut, -font.width(cut) / 2, 0, INK, false);
        g.pose().popPose();
        g.pose().popPose();
        if (c.kind() == Kind.WIND) { // in screen space: the scene keeps its own projection
            String style = c.id().isEmpty() ? WindGuide.automatic(here) : WindSkin.draw(c.id());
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
    private void body(GuiGraphics g, Card c, int cx, int base, int room, int width) {
        var p = poster(c);
        String subject = p != null
                ? p.subject()
                : GuideDef.of(c.id()) != null ? GuideDef.of(c.id()).subject() : c.id();
        String key =
                c.kind() + c.id() + (p == null ? "" : p.subject() + p.look().hashCode());
        var e = bodies.computeIfAbsent(key, k -> {
            var m = model(subject);
            if (m == null) return null;
            try { // a copy of its own, with the look of the capture
                var copy = SafeDraw.living(m.getType(), minecraft.level);
                if (copy != null && p != null) MobGuide.look(copy, p.look());
                if (copy != null && p != null) copy.setItemSlot(EquipmentSlot.MAINHAND, p.held());
                return copy;
            } catch (RuntimeException | LinkageError ex) {
                return m;
            }
        });
        if (e == null || SafeDraw.failed(e.getType())) {
            drawIcon(g, Leading.icon(subject), cx, base - room / 2);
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

    // ---- the right page

    private void drawPage(GuiGraphics g, int mouseX, int mouseY) {
        band(g, rx - 1, ry - 1, rx + RW + 1, ry + 22);
        sheet(g, rx, top, rx + RW, bottom);
        if (open == null) {
            frame(g, rx, top);
            text(g, Component.translatable("screen.guidingwind.choose.guides"), rx + 2, ry + 1, RW - 4, 2, CREAM);
            return;
        }
        var p = poster(open);
        // Its name, and what it is when that says more (its species), on one line.
        String title = name(open).getString(),
                kind = p != null ? GuideDef.name(p.subject()).getString() : "";
        boolean both = !kind.isEmpty() && !kind.equals(title);
        int kw = both ? Math.min(RW / 2, font.width(kind)) : 0;
        int starX = rx + RW - 13;
        g.drawString(font, fit(title, RW - 20 - kw), rx + 3, ry + 7, CREAM, false);
        if (both) g.drawString(font, fit(kind, kw), starX - 4 - kw, ry + 7, BAND_SOFT, false);
        boolean fav = favourite(open), overStar = over(mouseX, mouseY, starX - 2, ry + 3, 14, 14);
        Ink.star(g, starX, ry + 6, fav ? GOLD : overStar ? CREAM : BAND_SOFT);
        Component favName = Component.translatable(
                fav ? "screen.guidingwind.favorites.remove" : "screen.guidingwind.favorites.add");
        if (overStar)
            book.tooltip(List.of(
                    favName,
                    Component.translatable("screen.guidingwind.favorites.hint").withStyle(ChatFormatting.GRAY)));
        Card starred = open;
        book.hits.add(new Hit(starX - 2, ry + 3, starX + 12, ry + 17, () -> star(starred), favName.getString()));
        int mh = p != null ? 50 : 72; // the model; below it, what can be written
        g.enableScissor(rx + 1, top + 1, rx + RW - 1, top + mh);
        if (open.kind() == Kind.WIND) {
            String style = open.id().isEmpty() ? WindGuide.automatic(here) : WindSkin.draw(open.id());
            WindPreview3D.draw(g, rx + 6, top + 4, rx + RW - 6, top + mh - 2, style, WindPacks.of(style));
        } else {
            GuideDef d = GuideDef.of(open.choice());
            String subject = d == null ? open.id() : d.subject();
            drawMob(g, subject, Leading.icon(subject), top + mh - 6);
        }
        g.disableScissor();
        int y = top + mh + 2;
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
        } else text(g, story(open), rx + 4, y, RW - 8, (bottom - y - 2) / 10, INK_SOFT);
        frame(g, rx, top);
        // Choose it: everywhere, or where (four places open above the button); its settings.
        List<String> where = places(open), can = allowed(open);
        boolean everywhere = where.containsAll(can);
        Component all = Component.translatable("screen.guidingwind.guides.everywhere_go"),
                one =
                        Component.translatable(
                                placesOpen
                                        ? "screen.guidingwind.guides.where_open"
                                        : "screen.guidingwind.guides.where");
        int w1 = font.width(all) + 8, w3 = 20, w2 = RW - w1 - 2 * w3 - 6, x = rx;
        if (everywhere) { // already leading everywhere: the button is lit, as a place is
            g.fill(x, foot, x + w1, foot + BTN_H, BAND);
            g.fill(x, foot, x + 2, foot + BTN_H, GOLD);
            g.drawString(font, all, x + (w1 - font.width(all)) / 2 + 1, foot + (BTN_H - 8) / 2, CREAM, false);
        } else
            book.button(g, x, foot, w1, all.getString(), Style.WAX, mouseX, mouseY, () -> {
                placesOpen = false;
                choose(open, allowed(open));
            });
        if (over(mouseX, mouseY, x, foot, w1, BTN_H))
            book.tooltip(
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
        book.button(g, x, foot, w2, fit(one, w2 - 6), Style.WAX, mouseX, mouseY, () -> placesOpen = !placesOpen);
        x += w2 + 2;
        boolean may = open.kind() == Kind.WIND
                || GuideAccess.creative()
                || GuideAccess.tweaks(); // the server may keep the guides' settings to itself
        book.button(g, x, foot, w3, "", may ? Style.WAX : Style.LOCKED, mouseX, mouseY, may ? this::settings : null);
        Component gear = Component.translatable(
                may ? "screen.guidingwind.guides.settings" : "screen.guidingwind.guides.settings_no");
        book.name(gear);
        pixels(g, GEAR, x + (w3 - 7) / 2, foot + (BTN_H - 7) / 2, may ? CREAM : INK_SOFT);
        if (over(mouseX, mouseY, x, foot, w3, BTN_H)) book.tooltip(List.of(gear));
        x += w3 + 2;
        // Throw it away: the player's own posters and winds only, after a second click.
        Component why = deletable(open);
        boolean sure = System.currentTimeMillis() - askedDelete < 3000 && open.equals(toDelete);
        book.button(
                g,
                x,
                foot,
                w3,
                sure ? "?" : "",
                why == null ? Style.WAX : Style.LOCKED,
                mouseX,
                mouseY,
                why == null ? this::delete : null);
        book.name(
                why != null
                        ? why
                        : Component.translatable(
                                sure ? "screen.guidingwind.guides.delete_sure" : "screen.guidingwind.guides.delete"));
        if (!sure) pixels(g, BIN, x + (w3 - 7) / 2, foot + (BTN_H - 7) / 2, why == null ? CREAM : INK_SOFT);
        if (over(mouseX, mouseY, x, foot, w3, BTN_H))
            book.tooltip(List.of(
                    why != null
                            ? why
                            : Component.translatable(
                                    sure
                                            ? "screen.guidingwind.guides.delete_sure"
                                            : "screen.guidingwind.guides.delete")));
        if (placesOpen) drawPlaces(g, whereX, w2, where, mouseX, mouseY);
    }

    private boolean placesOpen;
    private long askedDelete;
    private Card toDelete;

    /** Why it cannot be thrown away (null: it can): only what the player made or captured. */
    private Component deletable(Card c) {
        if (c.kind() == Kind.POSTER) return null;
        if (c.kind() == Kind.WIND && WindPacks.customs().contains(c.id())) return null;
        return Component.translatable("screen.guidingwind.guides.delete_no");
    }

    private void delete() {
        if (open == null || deletable(open) != null) return;
        field = null;
        if (!open.equals(toDelete) || System.currentTimeMillis() - askedDelete > 3000) { // the first click only asks
            toDelete = open;
            askedDelete = System.currentTimeMillis();
            return;
        }
        if (open.kind() == Kind.POSTER) send("delete", open.id(), new CompoundTag());
        else {
            WindPacks.forget(open.id());
            WindPacks.save();
        }
        book.speak(Component.translatable("screen.guidingwind.guides.deleted", name(open))
                .getString());
        toDelete = null;
        open = null;
        SHOWN.remove(creatures);
        refresh();
    }

    /** The four kinds of place, risen above the button: lit where it leads; a click adds or takes away that place. */
    private void drawPlaces(GuiGraphics g, int x, int w, List<String> where, int mouseX, int mouseY) {
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        int h = 13, y = foot - 2 - WindPacks.PLACES.size() * h;
        int pw = Math.max(
                w,
                WindPacks.PLACES.stream()
                        .mapToInt(pl -> font.width(MyWindsScreen.place(pl)) + 12)
                        .max()
                        .orElse(w));
        int px = Math.min(x, rx + RW - pw);
        g.fill(px - 2, y - 2, px + pw + 2, foot - 1, 0xF0241208);
        List<String> can = allowed(open), auto = byAutomatic(open);
        for (String pl : WindPacks.PLACES) {
            boolean on = where.contains(pl),
                    hover = over(mouseX, mouseY, px, y, pw, h - 1),
                    fits = can.contains(pl),
                    picked = auto.contains(pl);
            if (!fits) { // the guide is kept to other places
                g.fill(px, y, px + pw, y + h - 1, 0xFF3A2A1C);
                Component n = MyWindsScreen.place(pl);
                g.drawString(font, fit(n, pw - 8), px + 5, y + 2, 0xFF7A6A58, false);
                if (hover) book.tooltip(List.of(Component.translatable("screen.guidingwind.guides.not_here")));
                y += h;
                continue;
            }
            if (on || picked) { // pressed: chosen here, or picked here by Automatic (a lighter press)
                g.fill(px, y, px + pw, y + h - 1, picked ? 0xFF6E4A2A : BAND);
                g.fill(px, y, px + 2, y + h - 1, picked ? BAND_SOFT : GOLD);
            } else raised(g, px, y, px + pw, y + h - 1, STRIP, hover);
            Component n = MyWindsScreen.place(pl);
            g.drawString(font, fit(n, pw - 8), px + 5, y + 2, on || picked ? CREAM : hover ? INK_RED : INK, false);
            book.hits.add(new Hit(
                    px,
                    y,
                    px + pw,
                    y + h - 1,
                    () -> togglePlace(pl, on),
                    n.getString())); // picked by Automatic: a click makes it chosen
            if (picked && hover)
                book.tooltip(List.of(Component.translatable("screen.guidingwind.guides.by_automatic")));
            if (pl.equals(here) && hover)
                book.tooltip(List.of(Component.translatable("screen.guidingwind.winds.here")));
            y += h;
        }
        g.pose().popPose();
    }

    /** The places this card may lead in: a wind everywhere; a guide where its maker allowed it. */
    private List<String> allowed(Card c) {
        if (c.kind() == Kind.WIND) return WindPacks.PLACES;
        return WindPacks.PLACES.stream()
                .filter(pl -> GuideAccess.fits(c.choice(), pl))
                .toList();
    }

    private void togglePlace(String place, boolean on) {
        if (!on) {
            choose(open, List.of(place));
            return;
        }
        ClientConfig.GUIDE.set("");
        GuideDef.chooseFor(place, ""); // that place goes back to its wind
        if (open.kind() == Kind.WIND) WindPacks.choose(place, null);
        WindPacks.save();
        ClientConfig.SPEC.save();
    }

    private static final String[] BIN = {"..###..", "#######", ".#####.", ".#.#.#.", ".#.#.#.", ".#.#.#.", "..###.."};
    private static final String[] HAND = {".#.#.#.", ".#.#.#.", ".#####.", "######.", ".#####.", "..###..", "..###.."};
    private static final String[] GEAR = {"..#.#..", ".#####.", "##...##", ".#...#.", "##...##", ".#####.", "..#.#.."};

    /** A line of the poster that can be written on: its label, then its value (with the line being written). */
    private int line(GuiGraphics g, String key, Component label, String value, int y, int mouseX, int mouseY) {
        boolean editing = key.equals(field), hover = over(mouseX, mouseY, rx + 2, y, RW - 4, 11);
        g.drawString(font, label, rx + 4, y + 2, INK_SOFT, false);
        int vx = rx + 6 + font.width(label), vw = rx + RW - 4 - vx;
        if (editing || hover) g.fill(vx - 2, y, rx + RW - 3, y + 11, editing ? 0x40FFF3CE : 0x22603C1E);
        String shown = editing ? draft + (System.currentTimeMillis() / 400 % 2 == 0 ? "_" : "") : value;
        g.drawString(font, font.plainSubstrByWidth(shown, vw, editing), vx, y + 2, editing ? INK_RED : INK, false);
        book.hits.add(new Hit(rx + 2, y, rx + RW - 2, y + 11, () -> write(key, value), label.getString()));
        if (hover && key.equals("price"))
            book.tooltip(List.of(Component.translatable("screen.guidingwind.guides.price_wip")
                    .withStyle(ChatFormatting.GOLD)));
        return y + 12;
    }

    /** What it holds, written as the other lines: its label, a small picture of the item and its name; a click gives it another. */
    private int held(GuiGraphics g, GuideAccess.Poster p, int y, int mouseX, int mouseY) {
        Component label = Component.translatable("screen.guidingwind.guides.holds");
        boolean hover = over(mouseX, mouseY, rx + 2, y, RW - 4, 11);
        g.drawString(font, label, rx + 4, y + 2, INK_SOFT, false);
        int vx = rx + 6 + font.width(label);
        if (hover) g.fill(vx - 2, y, rx + RW - 3, y + 11, 0x22603C1E);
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
                font,
                font.plainSubstrByWidth(what, rx + RW - 4 - vx),
                vx,
                y + 2,
                p.held().isEmpty() ? INK_SOFT : INK,
                false);
        book.hits.add(new Hit(rx + 2, y, rx + RW - 2, y + 11, () -> hold(p), label.getString()));
        if (hover)
            book.tooltip(List.of(
                    Component.translatable("screen.guidingwind.guides.give_item"),
                    Component.translatable(
                                    GuideAccess.creative()
                                            ? "screen.guidingwind.guides.give_any"
                                            : "screen.guidingwind.guides.give_own")
                            .withStyle(ChatFormatting.GRAY)));
        return y + 12;
    }

    private void lore(GuiGraphics g, GuideAccess.Poster p, int y, int mouseX, int mouseY) {
        boolean editing = "lore".equals(field), hover = over(mouseX, mouseY, rx + 2, y, RW - 4, bottom - y - 2);
        if (editing || hover) g.fill(rx + 3, y - 1, rx + RW - 3, bottom - 2, editing ? 0x40FFF3CE : 0x22603C1E);
        String text = editing
                ? draft + (System.currentTimeMillis() / 400 % 2 == 0 ? "_" : "")
                : p.lore().isEmpty()
                        ? Component.translatable("screen.guidingwind.guides.lore_empty")
                                .getString()
                        : p.lore();
        text(
                g,
                Component.literal(text),
                rx + 5,
                y + 1,
                RW - 10,
                Math.max(1, (bottom - y - 3) / 10),
                editing ? INK_RED : p.lore().isEmpty() ? INK_SOFT : INK);
        book.hits.add(new Hit(
                rx + 2,
                y,
                rx + RW - 2,
                bottom - 2,
                () -> write("lore", p.lore()),
                Component.translatable("screen.guidingwind.guides.lore").getString()));
    }

    private Component story(Card c) {
        String key = "screen.guidingwind.lore."
                + (c.id().isEmpty() ? "automatic" : c.id().replace(':', '.').replace('/', '.'));
        if (I18n.exists(key)) return Component.translatable(key);
        if (c.kind() == Kind.OTHER) {
            var id = ResourceLocation.tryParse(c.id());
            var pack = id == null ? null : WindPacks.all().get(id);
            if (pack != null && pack.guide() != null && pack.guide().has("lore"))
                return Component.literal(pack.guide().get("lore").getAsString());
            return Component.translatable("screen.guidingwind.lore.creature", name(c));
        }
        return Component.translatable(
                c.kind() == Kind.NEW ? "screen.guidingwind.guides.new_hint" : "screen.guidingwind.lore.wind");
    }

    // ---- what it does

    private void send(String action, String key, CompoundTag data) {
        PacketDistributor.sendToServer(new GuideEditPayload(action, key, data));
    }

    private void hold(GuideAccess.Poster p) {
        if (GuideAccess.creative())
            minecraft.setScreen(IdPickerScreen.items(book, id -> {
                CompoundTag d = new CompoundTag();
                if (!id.isEmpty()) d.putString("item", id);
                send("hold", p.key(), d);
            }));
        else
            minecraft.setScreen(IdPickerScreen.inventory(book, slot -> {
                CompoundTag d = new CompoundTag();
                if (!slot.isEmpty()) d.putInt("slot", Integer.parseInt(slot));
                send("hold", p.key(), d);
            }));
    }

    private void write(String key, String value) {
        if (key.equals(field)) {
            keep();
            return;
        }
        if (field != null) keep();
        field = key;
        draft = new StringBuilder(
                key.equals("name")
                                && poster(open) != null
                                && poster(open).name().isEmpty()
                        ? ""
                        : value);
    }

    /** What was written goes to the poster. */
    private void keep() {
        var p = poster(open);
        if (field == null || p == null) {
            field = null;
            return;
        }
        CompoundTag d = new CompoundTag();
        String s = draft.toString().trim();
        if (field.equals("price"))
            d.putInt("price", s.isEmpty() ? 0 : (int) Math.min(Integer.MAX_VALUE, Long.parseLong(s)));
        else d.putString(field, s);
        send("edit", p.key(), d);
        field = null;
    }

    @Override
    boolean writing() {
        return field != null;
    }

    @Override
    void typed(char c) {
        if (field == null) return;
        if (field.equals("price")
                ? Character.isDigit(c) && draft.length() < 9
                : c >= ' ' && draft.length() < (field.equals("name") ? 32 : 400)) draft.append(c);
    }

    private void settings() {
        if (open == null || open.kind() == Kind.NEW) return;
        if (open.kind() == Kind.WIND)
            minecraft.setScreen(
                    new WindWorkshopScreen(book, open.id().isEmpty() ? WindGuide.automatic(here) : open.id()));
        else minecraft.setScreen(new GuideScreen(book, null, open.choice()));
    }

    private void done() {
        keep();
        open = null;
        SHOWN.remove(creatures);
    }

    private void create() {
        if (creatures) {
            known = GuideAccess.posters().size();
            askedNew = true;
            send("create", "", new CompoundTag());
        } else minecraft.setScreen(ParticleBrowserScreen.forNew(new WindWorkshopScreen(book, WindPacks.newCustom())));
    }

    /** The places where this wind leads because the book picks it there (Automatic), not because it was chosen. */
    private List<String> byAutomatic(Card c) {
        if (c.kind() != Kind.WIND
                || c.id().isEmpty()
                || !ClientConfig.GUIDE.get().isBlank()) return List.of();
        return WindPacks.PLACES.stream()
                .filter(pl -> GuideDef.chosenFor(pl).isEmpty()
                        && WindPacks.chosen(pl) == null
                        && WindSkin.base(WindGuide.automatic(pl)).equals(c.id()))
                .toList();
    }

    /** The places it leads in now; all four: everywhere. */
    private List<String> places(Card c) {
        List<String> out = new ArrayList<>();
        String global = ClientConfig.GUIDE.get().trim();
        for (String place : WindPacks.PLACES) {
            String chosen = global.isEmpty() ? GuideDef.chosenFor(place) : global;
            String w = WindPacks.chosen(place);
            if (c.kind() != Kind.WIND
                    ? c.choice().equals(chosen)
                    : chosen.isEmpty()
                            && (c.id().isEmpty()
                                    ? w == null
                                    : w != null && WindSkin.base(w).equals(c.id()))) out.add(place);
        }
        return out;
    }

    private void choose(Card c, List<String> where) {
        ClientConfig.GUIDE.set(""); // one choice for everywhere would hide the others
        for (String place : where) {
            GuideDef.chooseFor(place, c.kind() == Kind.WIND ? "" : c.choice());
            if (c.kind() == Kind.WIND) WindPacks.choose(place, c.id().isEmpty() ? null : c.id());
        }
        WindPacks.save();
        ClientConfig.SPEC.save();
        book.speak(Component.translatable("screen.guidingwind.guides.chosen", name(c))
                .getString());
    }

    // ---- the mouse and the keys

    @Override
    boolean clicked(double mx, double my, int button) {
        if (button == 1) { // right-click: a favourite
            int i = cardAt(mx, my);
            if (i < 0) return false;
            star(cards.get(i));
            return true;
        }
        if (button != 0) return false;
        int i = cardAt(mx, my);
        if (i < 0) {
            if (field != null && !over((int) mx, (int) my, rx, top, RW, bottom - top)) keep();
            return false;
        }
        pressed = cards.get(i);
        pressedAt = System.currentTimeMillis();
        pressX = mx;
        pressY = my;
        dragging = false;
        return true;
    }

    @Override
    boolean dragged(double mx, double my, double dx, double dy) {
        mouseX = mx;
        mouseY = my;
        if (pressed != null) return true;
        return super.dragged(mx, my, dx, dy);
    }

    @Override
    void released() {
        super.released();
        Card c = pressed;
        pressed = null;
        if (c == null) return;
        if (dragging) {
            dragging = false;
            int onto = cardAt(mouseX, mouseY);
            if (onto >= 0 && cards.get(onto) != c && cards.get(onto).kind() != Kind.NEW) {
                swap(c, cards.get(onto));
                return;
            }
            if (onBar(mouseX, mouseY) && c.kind() == Kind.POSTER) { // packaged into the inventory
                if (c.equals(open)) {
                    keep();
                    open = null;
                }
                send("pack", c.id(), new CompoundTag());
                book.speak(Component.translatable("screen.guidingwind.guides.packed", name(c))
                        .getString());
            }
            return;
        }
        if (c.kind() == Kind.NEW) create();
        else show(c);
    }

    @Override
    void scrolled(double mx, double my, double sy) {
        if (mx < rx) boardScroll = Mth.clamp(boardScroll - sy * 20, 0, maxBoard());
    }

    @Override
    boolean key(int key) {
        if (field != null) {
            switch (key) {
                case GLFW.GLFW_KEY_BACKSPACE -> {
                    if (!draft.isEmpty()) draft.setLength(draft.length() - 1);
                }
                case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> keep();
                case GLFW.GLFW_KEY_ESCAPE -> field = null;
                default -> {}
            }
            return true;
        }
        int i = open == null ? -1 : cards.indexOf(open);
        switch (key) {
            case GLFW.GLFW_KEY_LEFT, GLFW.GLFW_KEY_UP -> {
                if (!cards.isEmpty()) showAt(Math.floorMod(i - 1, cards.size()));
            }
            case GLFW.GLFW_KEY_RIGHT, GLFW.GLFW_KEY_DOWN -> {
                if (!cards.isEmpty()) showAt(Math.floorMod(i + 1, cards.size()));
            }
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> {
                if (open != null) choose(open, WindPacks.PLACES);
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    private void showAt(int i) {
        Card c = cards.get(i);
        if (c.kind() == Kind.NEW) return;
        show(c);
        int[] p = at(i);
        if (p[1] < boardTop()) boardScroll = Mth.clamp(boardScroll - (boardTop() - p[1]) - 2, 0, maxBoard());
        if (p[1] + PH > boardBottom())
            boardScroll = Mth.clamp(boardScroll + p[1] + PH - boardBottom() + 2, 0, maxBoard());
    }

    @Override
    void drawView(GuiGraphics g, int mouseX, int mouseY) {}

    @Override
    void leave() {}

    @Override
    void layout() {}
}
