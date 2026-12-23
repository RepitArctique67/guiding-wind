package com.repit.guidingwind.client.screen;

import static com.repit.guidingwind.client.screen.Ink.*;

import com.repit.guidingwind.client.AtlasMap;
import com.repit.guidingwind.client.screen.CompassScreen.*;
import com.repit.guidingwind.compat.aeronautics.AeronauticsCompat;
import com.repit.guidingwind.item.CompassFeature;
import com.repit.guidingwind.network.*;
import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.*;
import net.minecraft.world.item.*;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.network.PacketDistributor;

/** The player's map (Antique Atlas, Surveyor), or the list of its landmarks. */
final class AtlasPage extends SplitPage {
    AtlasPage(CompassScreen book, Category chapter) {
        super(book, chapter);
    }

    @Override
    void build(String q, List<String> modTokens) {
        for (var m : marks()) {
            if (!q.isEmpty() && !m.name().toLowerCase(Locale.ROOT).contains(q)) continue;
            shown.add(new Row(
                    Kind.ACTION,
                    null,
                    0,
                    Component.literal(m.name()),
                    wayTo(m.pos()),
                    new ItemStack(Items.MAP),
                    "",
                    null,
                    "",
                    m.id(),
                    -1));
        }
    }

    /** The landmarks, nearest first. */
    private List<OpenCompassPayload.AtlasMark> marks() {
        String craft = AeronauticsCompat.AIRCRAFT_MARK;
        boolean aircraft = CompassFeature.AIRCRAFT.in(book.progress.features()); // they need their own bookmark
        return book.atlas.stream()
                .filter(m -> aircraft || !m.id().startsWith(craft))
                .sorted(Comparator.comparingInt(m -> blocksTo(m.pos())))
                .toList();
    }

    private OpenCompassPayload.AtlasMark mark(Row r) {
        for (var m : book.atlas) if (m.id().equals(r.missionKey())) return m;
        return null;
    }

    /** The middle of the view (world x, z), its zoom (pixels per block), and where the map was painted: again when the view goes far. */
    private static double atlasX, atlasZ, atlasZoom = 1;

    private BlockPos builtAt;
    private boolean painted;
    private long movedAt;

    /** The map is drawn when Surveyor knows terrain; otherwise a needle shows the way. */
    private boolean mapped() {
        if (!AtlasMap.available() || minecraft.player == null) return false;
        if (builtAt == null) {
            atlasX = minecraft.player.getX();
            atlasZ = minecraft.player.getZ();
        }
        BlockPos middle = BlockPos.containing(atlasX, 0, atlasZ);
        if (builtAt == null
                || Math.max(Math.abs(builtAt.getX() - atlasX), Math.abs(builtAt.getZ() - atlasZ)) > 96
                        && System.currentTimeMillis() - movedAt > 200) {
            painted = AtlasMap.build(minecraft.level, middle);
            builtAt = middle;
        }
        return painted;
    }

    @Override
    void opened() {
        super.opened();
        builtAt = null; // the map is painted again when its page opens
    }

    /** Nothing under a map: its tiles are see-through, and it moves. The rose stays with the needle, when there is no map. */
    @Override
    String figureOf() {
        return !shown.isEmpty() && mapped() ? "" : super.figureOf();
    }

    /** Centred on the line chosen. */
    @Override
    void changed() {
        var m = chosen == null ? null : mark(chosen);
        if (m == null || !mapped()) return;
        atlasX = m.pos().getX() + 0.5;
        atlasZ = m.pos().getZ() + 0.5;
        movedAt = System.currentTimeMillis();
    }

    @Override
    void draw(GuiGraphics g, int mouseX, int mouseY) {
        super.draw(g, mouseX, mouseY);
        if (chosen == null && !shown.isEmpty() && mapped()) { // the map can be explored before anything is chosen
            drawMap(g, mouseX, mouseY);
            frame(g, rx, top);
        }
    }

    @Override
    void drawView(GuiGraphics g, int mouseX, int mouseY) {
        if (mapped()) {
            drawMap(g, mouseX, mouseY);
            return;
        }
        var m = mark(chosen);
        if (m != null) drawBearing(g, m.pos());
    }

    /** The explored land in the book's inks; landmarks as red marks, the chosen one ringed; you, a cross. */
    private void drawMap(GuiGraphics g, int mouseX, int mouseY) {
        boolean atlasMod = ModList.get().isLoaded("antique_atlas");
        int end = atlasMod ? bottom - 17 : bottom, cx = rx + RW / 2, cy = (top + end) / 2;
        g.enableScissor(rx + 1, top + 1, rx + RW - 1, end);
        // Antique Atlas's own hand-drawn tiles when it is installed; else Surveyor's terrain in the book's inks.
        if (!AtlasMap.drawTiles(g, minecraft.level, atlasX, atlasZ, atlasZoom, cx, cy, RW, end - top)) {
            var pose = g.pose();
            pose.pushPose();
            pose.translate(
                    cx - (atlasX - AtlasMap.originX) * atlasZoom, cy - (atlasZ - AtlasMap.originZ) * atlasZoom, 0);
            pose.scale((float) atlasZoom, (float) atlasZoom, 1);
            int s = AtlasMap.SIZE;
            g.blit(AtlasMap.TEXTURE, 0, 0, 0, 0, s, s, s, s);
            pose.popPose();
        }
        for (int i = 0; i < shown.size(); i++) {
            var m = mark(shown.get(i));
            if (m == null) continue;
            int sx = cx + (int) Math.round((m.pos().getX() + 0.5 - atlasX) * atlasZoom),
                    sy = cy + (int) Math.round((m.pos().getZ() + 0.5 - atlasZ) * atlasZoom);
            if (sx < rx + 2 || sx >= rx + RW - 2 || sy < top + 2 || sy >= end - 2) continue;
            boolean hover = over(mouseX, mouseY, sx - 4, sy - 4, 9, 9), on = shown.get(i) == chosen;
            g.fill(sx - 2, sy - 1, sx + 3, sy + 2, hover ? INK : INK_RED); // a little wax mark
            g.fill(sx - 1, sy - 2, sx + 2, sy + 3, hover ? INK : INK_RED);
            if (on) outline(g, sx - 5, sy - 5, sx + 6, sy + 6, INK_RED);
            int k = i;
            book.hits.add(new Hit(
                    sx - 4,
                    sy - 4,
                    sx + 5,
                    sy + 5,
                    () -> pick(k),
                    m.name() + " (" + shown.get(i).subtitle() + ")"));
            if (hover)
                book.tooltip(List.of(
                        Component.literal(m.name()),
                        Component.literal(shown.get(i).subtitle()).withStyle(ChatFormatting.GRAY)));
        }
        var p = minecraft.player;
        if (p != null) { // you are here
            int px = cx + (int) Math.round((p.getX() - atlasX) * atlasZoom),
                    py = cy + (int) Math.round((p.getZ() - atlasZ) * atlasZoom);
            g.fill(px - 3, py, px + 4, py + 1, INK);
            g.fill(px, py - 3, px + 1, py + 4, INK);
        }
        g.disableScissor();
        if (!atlasMod) return;
        String open = Component.translatable("screen.guidingwind.atlas.open").getString();
        boolean hover = over(mouseX, mouseY, rx + 3, end, RW - 6, 16);
        raised(g, rx + 4, end, rx + RW - 5, end + 14, STRIP, hover);
        g.drawString(
                font,
                fit(open, RW - 10),
                rx + (RW - Math.min(RW - 10, font.width(open))) / 2,
                end + 3,
                hover ? INK_RED : INK,
                false);
        book.hits.add(new Hit(rx + 3, end, rx + RW - 3, end + 16, AtlasMap::openAtlas, open));
    }

    @Override
    String note(Row r) {
        var m = mark(r);
        return m == null ? "" : String.valueOf(blocksTo(m.pos()));
    }

    @Override
    String emptyKey() {
        return !book.atlas.isEmpty()
                ? "screen.guidingwind.empty"
                : ModList.get().isLoaded("surveyor")
                        ? "screen.guidingwind.atlas.empty"
                        : "screen.guidingwind.atlas.missing";
    }

    @Override
    void leave() {
        PacketDistributor.sendToServer(new AtlasRoutePayload(chosen.missionKey()));
    }

    @Override
    void dragView(double dx, double dy) {
        atlasX -= dx / atlasZoom;
        atlasZ -= dy / atlasZoom;
        movedAt = System.currentTimeMillis();
    }

    @Override
    void zoomView(double sy) {
        atlasZoom = Mth.clamp(atlasZoom * (sy > 0 ? 1.2 : 1 / 1.2), 0.35, 4);
    }
}
