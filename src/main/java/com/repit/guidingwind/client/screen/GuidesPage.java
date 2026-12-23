package com.repit.guidingwind.client.screen;

import static com.repit.guidingwind.client.screen.Ink.*;

import com.repit.guidingwind.client.ClientConfig;
import com.repit.guidingwind.client.GuideAccess;
import com.repit.guidingwind.client.GuideDef;
import com.repit.guidingwind.client.GuideScreen;
import com.repit.guidingwind.client.WindGuide;
import com.repit.guidingwind.client.screen.CompassScreen.*;
import com.repit.guidingwind.client.wind.IdPickerScreen;
import com.repit.guidingwind.client.wind.ParticleBrowserScreen;
import com.repit.guidingwind.client.wind.PickWindScreen;
import com.repit.guidingwind.client.wind.WindFolder;
import com.repit.guidingwind.client.wind.WindPacks;
import com.repit.guidingwind.client.wind.WindRules;
import com.repit.guidingwind.client.wind.WindSkin;
import com.repit.guidingwind.client.wind.WindWorkshopScreen;
import com.repit.guidingwind.network.*;
import com.repit.guidingwind.network.GuideEditPayload;
import java.util.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.*;
import net.minecraft.world.item.*;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/**
 * Who shows the way, as posters pinned on a board: one board for the winds, one for the creatures, a switch above them.
 * On the creature board, the posters of the player (made in creative, or captured), the creatures free for all and the
 * packs' guides. A click opens it on the right page: its model, and what the player gave it (name, price, story, an item
 * to hold, its settings). Held long, a poster comes off the board; dropped on the parcel bar, it is packaged into an item.
 */
final class GuidesPage extends SplitPage {
    private final PosterBoard posters = new PosterBoard(this);
    private final PosterSheet sheet = new PosterSheet(this);

    enum Kind {
        WIND,
        POSTER,
        OTHER,
        NEW
    }

    /** A poster on the board: a wind style ("" is automatic), a player's poster (its key), another creature, or "+". */
    record Card(Kind kind, String id) {
        String choice() {
            return kind == Kind.POSTER ? GuideAccess.POSTER + id : id;
        }
    }

    static boolean creatures, sorted;
    /** The card shown on the right, for each board. */
    static final Map<Boolean, String> SHOWN = new HashMap<>();

    static final int PW = 56, PH = 60;
    /** The creatures' posters, two on a row, at the size of their paper; the winds', three on a row, smaller. */
    float scale() {
        return creatures ? 1f : 0.68f;
    }

    int cw() {
        return Math.round(PW * scale());
    }

    private int ch() {
        return Math.round(PH * scale());
    }

    final List<Card> cards = new ArrayList<>();
    final String here;
    Card open;
    double boardScroll;
    /** A poster pressed, and since when; dragged off the board once held. */
    Card pressed;

    private long pressedAt;
    private double pressX, pressY, mouseX, mouseY;
    boolean dragging, askedNew;
    private int known = -1;
    /** The field being written: name, price, lore; null: none. */
    String field;

    StringBuilder draft;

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

    private void fill(String query) {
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
        if (!query.isEmpty())
            cards.removeIf(
                    c -> !name(c).getString().toLowerCase(Locale.ROOT).contains(query) && !c.id().contains(query));
        List<String> order = List.of(ClientConfig.GUIDE_ORDER.get().split(";"));
        cards.sort(Comparator.comparingInt((Card c) -> {
            int i = order.indexOf(favKey(c));
            return i < 0 ? Integer.MAX_VALUE : i;
        })); // as the player moved them
        if (sorted) cards.sort(Comparator.comparingInt((Card c) -> -price(c)).thenComparing(c -> name(c).getString()));
        // stable: the starred ones first, each part in its order
        cards.sort(Comparator.comparing((Card c) -> !favourite(c)));
        if (creative && query.isEmpty()) cards.add(new Card(Kind.NEW, "")); // a new guide, or a new wind
    }

    @Override
    void build(String q, List<String> modTokens) {
        fill(q);
        String keep = SHOWN.get(creatures);
        open = null;
        for (Card c : cards) if (c.kind() != Kind.NEW && c.id().equals(keep)) open = c;
        boardScroll = Mth.clamp(boardScroll, 0, maxBoard());
    }

    void board(boolean c) {
        if (creatures == c) return;
        keep(); // what was being written goes to its poster
        creatures = c;
        boardScroll = 0;
        refresh();
    }

    private void show(Card card) {
        if (!card.equals(open)) keep(); // what was being written goes to its poster
        sheet.placesOpen = false;
        open = card;
        SHOWN.put(creatures, card.id());
        book.speak(name(card).getString());
    }

    GuideAccess.Poster poster(Card c) {
        return c != null && c.kind() == Kind.POSTER ? GuideAccess.poster(c.choice()) : null;
    }

    Component name(Card card) {
        return switch (card.kind()) {
            case WIND -> card.id().isEmpty()
                    ? Component.translatable("screen.guidingwind.automatic_short")
                    : WindPacks.name(WindSkin.draw(card.id()));
            case NEW -> Component.translatable(
                    creatures ? "screen.guidingwind.guides.new" : "screen.guidingwind.pick_wind.new");
            default -> GuideDef.name(card.choice());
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

    boolean favourite(Card c) {
        return c.kind() != Kind.NEW && favourites().contains(favKey(c));
    }

    void star(Card card) {
        if (card.kind() == Kind.NEW) return;
        List<String> l = new ArrayList<>(favourites());
        if (!l.remove(favKey(card))) l.add(favKey(card));
        ClientConfig.GUIDE_FAVOURITES.set(String.join(";", l));
        ClientConfig.SPEC.save();
        refresh();
    }

    /** Dropped on another poster: they change places. The starred ones stay first: two of them swap, or two of the others. */
    private void swap(Card first, Card second) {
        if (favourite(first) != favourite(second)) {
            book.speak(
                    Component.translatable("screen.guidingwind.guides.swap_no").getString());
            return;
        }
        List<Card> now = new ArrayList<>(cards);
        now.removeIf(c -> c.kind() == Kind.NEW);
        int i = now.indexOf(first), j = now.indexOf(second);
        if (i < 0 || j < 0) return;
        now.set(i, second);
        now.set(j, first);
        List<String> keys = new ArrayList<>();
        for (Card c : now) keys.add(favKey(c));
        // the other board's
        for (String k : ClientConfig.GUIDE_ORDER.get().split(";")) if (!k.isBlank() && !keys.contains(k)) keys.add(k);
        ClientConfig.GUIDE_ORDER.set(String.join(";", keys));
        sorted = false; // the player's own order is shown
        ClientConfig.SPEC.save();
        refresh();
    }

    private int price(Card c) {
        var p = poster(c);
        return p == null ? 0 : p.price();
    }

    int boardTop() {
        return listY + 13;
    }

    int boardBottom() {
        return listY + listH - (creatures ? 16 : 0);
    }

    int maxBoard() {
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

    int[] at(int i) {
        int[] p = place(i);
        return new int[] {listX + p[0], boardTop() + p[1] - (int) boardScroll, p[2]};
    }

    int cardAt(double mx, double my) {
        if (my < boardTop() || my > boardBottom()) return -1;
        for (int i = cards.size() - 1; i >= 0; i--) { // the one on top first
            int[] p = at(i);
            if (mx >= p[0] && mx < p[0] + cw() && my >= p[1] && my < p[1] + ch()) return i;
        }
        return -1;
    }

    /** The bar where a poster dropped is packaged. */
    boolean onBar(double mx, double my) {
        return creatures && mx >= listX - 2 && mx < listX + listW + 2 && my >= boardBottom() + 2 && my < listY + listH;
    }

    // ---- drawing

    @Override
    void draw(GuiGraphics graphics, int mouseX, int mouseY) {
        this.mouseX = mouseX;
        this.mouseY = mouseY;
        // the new poster came: open it
        if (askedNew
                && GuideAccess.posters().size() > known
                && !GuideAccess.posters().isEmpty()) {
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
        posters.drawBoard(graphics, mouseX, mouseY);
        sheet.drawPage(graphics, mouseX, mouseY);
    }

    // ---- what it does

    void send(String action, String key, CompoundTag data) {
        PacketDistributor.sendToServer(new GuideEditPayload(action, key, data));
    }

    void hold(GuideAccess.Poster poster) {
        if (GuideAccess.creative())
            minecraft.setScreen(IdPickerScreen.items(book, id -> {
                CompoundTag d = new CompoundTag();
                if (!id.isEmpty()) d.putString("item", id);
                send("hold", poster.key(), d);
            }));
        else
            minecraft.setScreen(IdPickerScreen.inventory(book, slot -> {
                CompoundTag d = new CompoundTag();
                if (!slot.isEmpty()) d.putInt("slot", Integer.parseInt(slot));
                send("hold", poster.key(), d);
            }));
    }

    void write(String key, String value) {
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
        var poster = poster(open);
        if (field == null || poster == null) {
            field = null;
            return;
        }
        CompoundTag data = new CompoundTag();
        String s = draft.toString().trim();
        if (field.equals("price"))
            data.putInt("price", s.isEmpty() ? 0 : (int) Math.min(Integer.MAX_VALUE, Long.parseLong(s)));
        else data.putString(field, s);
        send("edit", poster.key(), data);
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

    void settings() {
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
    List<String> byAutomatic(Card card) {
        if (card.kind() != Kind.WIND
                || card.id().isEmpty()
                || !ClientConfig.GUIDE.get().isBlank()) return List.of();
        return WindPacks.PLACES.stream()
                .filter(pl -> GuideDef.chosenFor(pl).isEmpty()
                        && WindPacks.chosen(pl) == null
                        && WindSkin.base(WindGuide.automatic(pl)).equals(card.id()))
                .toList();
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
        Card card = pressed;
        pressed = null;
        if (card == null) return;
        if (dragging) {
            dragging = false;
            int onto = cardAt(mouseX, mouseY);
            if (onto >= 0 && cards.get(onto) != card && cards.get(onto).kind() != Kind.NEW) {
                swap(card, cards.get(onto));
                return;
            }
            if (onBar(mouseX, mouseY) && card.kind() == Kind.POSTER) { // packaged into the inventory
                if (card.equals(open)) {
                    keep();
                    open = null;
                }
                send("pack", card.id(), new CompoundTag());
                book.speak(Component.translatable("screen.guidingwind.guides.packed", name(card))
                        .getString());
            }
            return;
        }
        if (card.kind() == Kind.NEW) create();
        else show(card);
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
                if (open != null) sheet.choose(open, WindPacks.PLACES);
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    private void showAt(int i) {
        Card card = cards.get(i);
        if (card.kind() == Kind.NEW) return;
        show(card);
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
