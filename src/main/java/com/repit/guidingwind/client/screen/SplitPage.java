package com.repit.guidingwind.client.screen;

import static com.repit.guidingwind.client.screen.Ink.*;

import com.repit.guidingwind.client.Favorites;
import com.repit.guidingwind.client.SafeDraw;
import com.repit.guidingwind.client.WindGuide;
import com.repit.guidingwind.client.screen.CompassScreen.*;
import com.repit.guidingwind.network.*;
import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.*;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.*;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;

/**
 * The book's template: the list on the left page; on the right one what is chosen, its name, a view in a frame, the way there
 * and the gear. A click or the arrows choose, Enter or a double click leaves.
 */
abstract class SplitPage extends ListPage {
    /** The line chosen in each chapter, kept while the game runs. */
    private static final Map<String, Row> CHOSEN = new HashMap<>();

    static final int LINE = 18;
    /** The right page: its text, the frame of the view, the line of the buttons. */
    static final int RW = FRAME_W;

    int rx, ry, top, bottom, foot;
    Row chosen;
    private long clickedAt;
    /** How a creature was turned by hand. */
    private double turn;

    SplitPage(CompassScreen book, Category chapter) {
        super(book, chapter);
    }

    // ---- what each chapter says about a line

    /** It can be shown on the right. */
    boolean shows(Row r) {
        return r.kind() != Kind.HEADER && r.kind() != Kind.UNLOCK;
    }

    /** Another line is chosen. */
    void changed() {}

    /** The chapter whose drawing lies in the frame; empty: none. */
    String figureOf() {
        return chapter.key();
    }

    /** Inside the frame. */
    abstract void drawView(GuiGraphics g, int mouseX, int mouseY);

    /** The small text under the name. */
    String under() {
        return chosen.subtitle();
    }

    /** Why one cannot leave, null if one can. */
    Component hindrance() {
        int tier = lockedTier(chosen);
        return tier > 0
                ? Component.translatable("screen.guidingwind.preview.tier", tier)
                : price() != 0 && !canPay(price())
                        ? Component.translatable(
                                price() < 0 ? "screen.guidingwind.preview.hurt" : "screen.guidingwind.preview.poor",
                                price())
                        : null;
    }

    int price() {
        return chosen.cost();
    }

    String goKey() {
        return "screen.guidingwind.preview.go";
    }

    /** The button did something else than leaving. */
    boolean acts() {
        return false;
    }

    /** Leaves for what is chosen; only called when nothing hinders it. */
    abstract void leave();

    /** The end of a line of the list: its price unless the chapter has better to say. */
    String note(Row row) {
        return row.cost() == 0
                ? ""
                : (canPay(row.cost()) ? "" : CROSS)
                        + (row.cost() < 0 ? price(row.cost()).text() : String.valueOf(row.cost()));
    }

    // ---- the template

    @Override
    void place(int bx, int by) {
        listX = bx + 20;
        listY = by + 50;
        listW = 126;
        listH = 132;
        rx = bx + 170;
        ry = by + 19;
        top = ry + 23;
        bottom = top + FRAME_H;
        foot = bottom + 4;
    }

    @Override
    void opened() {
        choose(null, false); // the line kept for this chapter comes back with its list
        cursor = -1;
    }

    @Override
    int height(Row r) {
        return compact(r) ? LINE : super.height(r);
    }

    boolean compact(Row r) {
        return r.kind() == Kind.ENTRY || r.kind() == Kind.ACTION;
    }

    @Override
    void layout() {
        super.layout();
        if (chosen != null) {
            // the list was made again: the same line is still the one chosen
            for (Row r : shown) if (same(r, chosen)) chosen = r;
            return;
        }
        Row kept = CHOSEN.get(chapter.key()); // what was looked at last time
        for (int i = 0; kept != null && chosen == null && i < shown.size(); i++)
            if (same(kept, shown.get(i))) {
                choose(shown.get(i), false);
                cursor = i;
                if (tops[i] + LINE > scroll + listH) scroll = Mth.clamp(tops[i] - listH / 2.0, 0, maxScroll());
            }
    }

    final void choose(Row row, boolean keep) {
        if (keep) CHOSEN.put(chapter.key(), row);
        if (row != null && chosen != null && (row == chosen || same(row, chosen))) {
            chosen = row;
            return;
        }
        chosen = row;
        turn = 0;
        way = 0;
        changed();
    }

    @Override
    Row lit() {
        return chosen;
    }

    final boolean inView(double mx, double my) {
        return mx >= rx && mx < rx + RW && my >= top && my < bottom;
    }

    @Override
    void draw(GuiGraphics graphics, int mouseX, int mouseY) {
        listH = Leading.on() ? 108 : 132;
        if (Leading.on()) Leading.draw(this, graphics, listX - 3, listY + 111, mouseX, mouseY);
        drawList(graphics, mouseX, mouseY);
        sheet(graphics, rx, top, rx + RW, bottom);
        boolean closed = shown.stream().noneMatch(this::shows),
                nothing = chosen == null && closed && shown.stream().noneMatch(r -> r.kind() == Kind.HEADER);
        if (!nothing) band(graphics, rx - 1, ry - 1, rx + RW + 1, ry + 22);
        graphics.enableScissor(rx, top, rx + RW, bottom);
        if (!figureOf().isEmpty()) figure(graphics, figureOf(), rx, top - 5, chosen == null ? 0.95f : 0.6f);
        graphics.disableScissor();
        if (chosen == null) {
            frame(graphics, rx, top);
            if (!nothing) drawInvitation(graphics, closed); // otherwise the list says what to do
            return;
        }
        drawName(graphics, mouseX, mouseY);
        drawView(graphics, mouseX, mouseY);
        frame(graphics, rx, top);
        drawGo(graphics, mouseX, mouseY);
    }

    /** Nothing chosen yet: what to do, above and below the frame. {@code closed}: every section of the list is folded. */
    private void drawInvitation(GuiGraphics graphics, boolean closed) {
        text(
                graphics,
                Component.translatable(
                        closed ? "screen.guidingwind.choose.open" : "screen.guidingwind.choose." + chapter.key()),
                rx + 2,
                ry + 1,
                RW - 4,
                2,
                CREAM);
        sheet(graphics, rx, foot - 1, rx + RW - 21, foot + 19);
        text(
                graphics,
                Component.translatable(
                        closed ? "screen.guidingwind.preview.keys.open" : "screen.guidingwind.preview.keys"),
                rx + 2,
                foot,
                RW - 22,
                2,
                INK);
    }

    /** The button that leaves, with the price; locked, it says why under the mouse. */
    private void drawGo(GuiGraphics graphics, int mouseX, int mouseY) {
        Component why = hindrance();
        int w = RW - 20;
        book.button(
                graphics,
                rx,
                foot,
                w,
                fit(goLabel(why != null, w - 4), w - 4),
                why == null ? Style.WAX : Style.LOCKED,
                mouseX,
                mouseY,
                why == null ? this::go : null);
        if (why != null && over(mouseX, mouseY, rx, foot, w, BTN_H)) book.tooltip(List.of(why));
    }

    private String goLabel(boolean hindered, int room) {
        int tier = lockedTier(chosen);
        if (tier > 0)
            return Component.translatable("screen.guidingwind.tier.short", tier).getString();
        String go = Component.translatable(goKey()).getString();
        if (price() == 0) return go;
        String label = go + "  " + price(price()).text();
        // the price is never cut
        return price() > 0 && font.width(label) > room ? go + "  " + (hindered ? CROSS : "") + price() : label;
    }

    final boolean over(int mouseX, int mouseY, int x, int y, int w, int h) {
        return !book.menuOpen() && mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
    }

    /** Lines of text, at most so many. */
    final int text(GuiGraphics graphics, Component text, int x, int y, int w, int most, int color) {
        var lines = font.split(text, w);
        for (int i = 0; i < Math.min(most, lines.size()); i++)
            graphics.drawString(font, lines.get(i), x, y + i * 10, color, false);
        return Math.min(most, lines.size()) * 10;
    }

    /** Room kept at the right of the name. */
    int nameEnd() {
        return 0;
    }

    /** The whole name: on two lines when it needs them, the mod or the kind under it otherwise. */
    void drawName(GuiGraphics graphics, int mouseX, int mouseY) {
        int w = RW - 4 - nameEnd();
        var lines = font.split(chosen.title(), w);
        if (lines.isEmpty()) return;
        graphics.drawString(font, lines.get(0), rx + 2, ry + 1, CREAM, false);
        if (lines.size() == 1) slide(graphics, under(), rx + 2, ry + 12, RW - 4, BAND_SOFT, true);
        else {
            StringBuilder rest = new StringBuilder();
            for (var l : lines.subList(1, lines.size()))
                rest.append(rest.isEmpty() ? "" : " ").append(toText(l).trim());
            slide(graphics, rest.toString(), rx + 2, ry + 12, RW - 4, CREAM, true);
        }
        if ((lines.size() > 1 || font.width(under()) > RW) && over(mouseX, mouseY, rx, ry, w, 22))
            book.tooltip(List.of(chosen.title(), Component.literal(under()).withStyle(ChatFormatting.GRAY)));
    }

    /** One line: icon, name, and its price. The line shown on the right has a mark of wax. */
    @Override
    void drawEntry(GuiGraphics graphics, Row row, int ry, boolean hover) {
        mark(graphics, row, ry);
        if (!compact(row)) {
            super.drawEntry(graphics, row, ry, hover);
            return;
        }
        int tier = lockedTier(row);
        if (hover && row != chosen) graphics.fill(listX, ry, listX + listW, ry + LINE - 1, ROW_HOVER);
        graphics.renderItem(row.icon(), listX + 1, ry);
        boolean dark = negative(row);
        int ink = dark ? CREAM : tier > 0 ? INK_SOFT : INK, soft = dark ? BAND_SOFT : INK_SOFT;
        int end = listX + listW - 1;
        if (tier > 0) { // not yet in the book: its tier, after a little padlock
            String n = String.valueOf(tier);
            end -= font.width(n);
            graphics.drawString(font, n, end, ry + 5, soft, false);
            end -= 8;
            outline(graphics, end + 1, ry + 5, end + 5, ry + 9, soft);
            graphics.fill(end, ry + 8, end + 6, ry + 12, soft);
        } else {
            String note = note(row);
            end -= font.width(note);
            graphics.drawString(
                    font,
                    note,
                    end,
                    ry + 5,
                    dark
                            ? row.cost() == 0
                                    ? BAND_SOFT
                                    : !canPay(row.cost()) ? BAND_RED : row.cost() < 0 ? BAND_HEART : BAND_GREEN
                            : row.cost() == 0
                                    ? INK_SOFT
                                    : canPay(row.cost()) ? row.cost() < 0 ? INK_HEART : INK_GREEN : INK_RED,
                    false);
        }
        if (row.target() != null && Favorites.has(row.target())) {
            graphics.pose().pushPose();
            graphics.pose().translate(0, 0, 200); // above the item icon
            graphics.drawString(font, "\u2605", listX + 11, ry + 9, STAR_GOLD, true);
            graphics.pose().popPose();
        }
        int room = end - listX - 24;
        slide(graphics, row.title().getString(), listX + 20, ry + 5, room, ink, hover || row == chosen);
        if (hover && font.width(row.title()) > room) book.tooltip(List.of(row.title()));
        rule(graphics, listX + 4, ry + LINE - 1, listW - 8);
    }

    @Override
    boolean negative(Row r) {
        return r == chosen;
    }

    private void mark(GuiGraphics graphics, Row row, int ry) {
        if (row != chosen) return;
        graphics.fill(listX - 3, ry, listX + listW, ry + height(row) - 1, BAND);
        graphics.fill(listX - 3, ry, listX - 1, ry + height(row) - 1, GOLD);
    }

    @Override
    void move(int by) {
        super.move(by);
        if (cursor >= 0 && shows(shown.get(cursor))) choose(shown.get(cursor), true);
    }

    final void go() {
        if (chosen == null || hindrance() != null || acts()) return;
        WindGuide.expect(chosen.title().getString());
        leave();
        book.onClose();
    }

    /** Enter: the first line found is chosen, then one goes there; a heading folds. */
    @Override
    boolean key(int key) {
        if (key != GLFW.GLFW_KEY_ENTER && key != GLFW.GLFW_KEY_KP_ENTER) return super.key(key);
        Row row = cursor >= 0 && cursor < shown.size() ? shown.get(cursor) : null;
        if (row != null && row == chosen) go();
        else if (row != null) choose(row);
        else
            for (int i = 0; i < shown.size(); i++)
                if (shows(shown.get(i))) {
                    cursor = i;
                    choose(shown.get(i), true);
                    book.speak(narrate(shown.get(i)));
                    break;
                }
        return true;
    }

    /** A click shows it on the right; a double click goes there. */
    @Override
    void choose(Row row) {
        if (!shows(row)) {
            super.choose(row);
            return;
        }
        long now = System.currentTimeMillis();
        boolean twice = row == chosen && now - clickedAt < 300;
        clickedAt = now;
        choose(row, true);
        if (twice) go();
    }

    /** Chosen from the view (a mark on the map). */
    final void pick(int i) {
        cursor = i;
        double at = tops[i];
        if (at < scroll || at + LINE > scroll + listH) scroll = Mth.clamp(at - listH / 2.0, 0, maxScroll());
        choose(shown.get(i));
    }

    @Override
    boolean dragged(double mx, double my, double dx, double dy) {
        if (super.dragged(mx, my, dx, dy)) return true;
        if (!inView(mx, my)) return false;
        dragView(dx, dy);
        return true;
    }

    void dragView(double dx, double dy) {
        turn += dx * 0.02;
    }

    @Override
    void scrolled(double mx, double my, double sy) {
        if (inView(mx, my)) zoomView(sy);
        else super.scrolled(mx, my, sy);
    }

    void zoomView(double sy) {}

    // ---- things several chapters draw

    /** The way chosen among those of the line shown. */
    int way;

    private static final int WAY_H = 15, WAYS = 3;

    /** The top of the buttons of the ways, at the bottom of the view. */
    final int waysTop(int count) {
        return bottom - 5 - Math.min(WAYS, count) * WAY_H;
    }

    /** Each way a button, the one that will be followed in negative; three at a time, around the chosen one. */
    final void drawWays(GuiGraphics graphics, List<OpenCompassPayload.RouteEntry> ways, int mouseX, int mouseY) {
        int n = Math.min(WAYS, ways.size()), first = Mth.clamp(way - 1, 0, ways.size() - n), y = waysTop(ways.size());
        for (int i = first; i < first + n; i++, y += WAY_H) {
            var route = ways.get(i);
            int cost = MissionsPage.rowCost(route);
            boolean on = i == way, hover = over(mouseX, mouseY, rx + 3, y, RW - 6, WAY_H);
            if (on) {
                graphics.fill(rx + 4, y, rx + RW - 4, y + 14, BAND);
                graphics.fill(rx + 4, y, rx + 6, y + 14, GOLD);
            } else raised(graphics, rx + 4, y, rx + RW - 5, y + 14, STRIP, hover);
            String label = route.label().getString(),
                    price =
                            cost == 0
                                    ? ""
                                    : (canPay(cost) ? "" : CROSS)
                                            + (cost < 0 ? price(cost).text() : String.valueOf(cost));
            int room = RW - 18 - font.width(price) - (price.isEmpty() ? 0 : 4);
            slide(graphics, label, rx + 9, y + 3, room, on ? CREAM : INK, on || hover);
            graphics.drawString(
                    font,
                    price,
                    rx + RW - 8 - font.width(price),
                    y + 3,
                    on
                            ? canPay(cost) ? cost < 0 ? BAND_HEART : BAND_GREEN : BAND_RED
                            : canPay(cost) ? cost < 0 ? INK_HEART : INK_GREEN : INK_RED,
                    false);
            if (hover && font.width(label) > room) book.tooltip(List.of(route.label()));
            int k = i;
            book.hits.add(new Hit(
                    rx + 3,
                    y,
                    rx + RW - 3,
                    y + 14,
                    () -> {
                        way = k;
                        wayChanged();
                    },
                    label));
        }
    }

    void wayChanged() {}

    private final Map<String, LivingEntity> models = new HashMap<>();

    /** A copy of the creature, for the view only; none if it cannot be built or is not alive. */
    final LivingEntity model(String id) {
        if (models.containsKey(id)) return models.get(id);
        ResourceLocation rl = ResourceLocation.tryParse(id);
        var type = rl == null
                ? null
                : BuiltInRegistries.ENTITY_TYPE.getOptional(rl).orElse(null);
        LivingEntity e = minecraft.level == null ? null : SafeDraw.living(type, minecraft.level);
        models.put(id, e);
        return e;
    }

    /** A creature turning on a plinth, down to {@code base}; its icon if it has no model. */
    final void drawMob(GuiGraphics graphics, String id, ItemStack icon, int base) {
        int cx = rx + RW / 2, room = base - top - 15; // a margin over its head
        graphics.fill(cx - 26, base, cx + 26, base + 3, 0x66603C1E); // plinth
        graphics.fill(cx - 22, base - 1, cx + 22, base, 0xAA603C1E);
        var entity = model(id);
        if (entity == null || SafeDraw.failed(entity.getType())) {
            drawIcon(graphics, icon, cx, base - 26);
            return;
        }
        float scale = Math.min(
                40,
                Math.min(room / Math.max(0.4f, entity.getBbHeight()), 84 / Math.max(0.4f, entity.getBbWidth() * 1.3f)));
        float angle = (float) ((moves() ? System.currentTimeMillis() % 12000L / 12000.0 * Math.PI * 2 : 2.6) + turn);
        var rot = new Quaternionf().rotateZ((float) Math.PI).rotateX(-0.25f).rotateY(angle);
        graphics.enableScissor(rx + 1, top + 1, rx + RW - 1, base + 4);
        SafeDraw.draw(
                graphics.pose(),
                entity.getType(),
                () -> InventoryScreen.renderEntityInInventory(
                        graphics, cx, base, scale, new Vector3f(0, 0, 0), rot, null, entity));
        graphics.disableScissor();
    }

    /** An item, twice its size. */
    final void drawIcon(GuiGraphics graphics, ItemStack icon, int cx, int cy) {
        graphics.pose().pushPose();
        graphics.pose().translate(cx - 16, cy - 16, 0);
        graphics.pose().scale(2, 2, 2);
        graphics.renderItem(icon, 0, 0);
        graphics.pose().popPose();
    }

    /** Where a known place is from here: north at the top, a red needle toward it, a small one where the player looks. */
    final void drawBearing(GuiGraphics graphics, BlockPos to) {
        var player = minecraft.player;
        if (player == null) return;
        int cx = rx + RW / 2, cy = top + 59;
        double angle = Math.atan2(to.getX() + 0.5 - player.getX(), player.getZ() - to.getZ() - 0.5),
                look = Math.toRadians(player.getYRot() + 180);
        for (int i = 8; i <= 42; i++)
            for (int w = -1; w <= 1; w++)
                if (Math.abs(w) * 12 <= 42 - i) // the needle, thinner at its tip
                dot(
                            graphics,
                            cx + Math.sin(angle) * i + Math.cos(angle) * w,
                            cy - Math.cos(angle) * i + Math.sin(angle) * w,
                            INK_RED);
        for (int i = 46; i <= 53; i++) dot(graphics, cx + Math.sin(look) * i, cy - Math.cos(look) * i, INK);
        graphics.fill(cx - 2, cy - 2, cx + 3, cy + 3, INK);
        String n = Component.translatable("screen.guidingwind.north").getString();
        graphics.drawString(font, n, cx - font.width(n) / 2, top + 5, INK_RED, false);
    }

    private static void dot(GuiGraphics g, double x, double y, int color) {
        int ix = (int) Math.round(x), iy = (int) Math.round(y);
        g.fill(ix, iy, ix + 1, iy + 1, color);
    }

    final int blocksTo(BlockPos to) {
        var p = minecraft.player;
        return p == null ? 0 : (int) Math.hypot(to.getX() + 0.5 - p.getX(), to.getZ() + 0.5 - p.getZ());
    }

    /** "146 blocks, north-east". */
    final String wayTo(BlockPos to) {
        var player = minecraft.player;
        int d = player == null
                ? 0
                : Math.floorMod(
                        (int) Math.round(Math.atan2(to.getX() + 0.5 - player.getX(), player.getZ() - to.getZ() - 0.5)
                                / (Math.PI / 4)),
                        8);
        return Component.translatable(
                        "screen.guidingwind.way", blocksTo(to), Component.translatable("screen.guidingwind.way." + d))
                .getString();
    }
}
