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

/** The player's map (Antique Atlas, Surveyor), or the list of its landmarks. */
final class AtlasPage extends ListPage {
    AtlasPage(CompassScreen book, Category chapter) {
        super(book, chapter);
    }

    @Override
    void build(String q, List<String> modTokens) {
        var me = minecraft.player;
        for (var m : book.atlas) {
            if (!q.isEmpty() && !m.name().toLowerCase(Locale.ROOT).contains(q)) continue;
            int dist = me == null ? 0 : (int) Math.sqrt(me.distanceToSqr(m.pos().getX() + 0.5, me.getY(), m.pos().getZ() + 0.5));
            String id = m.id();
            shown.add(new Row(Kind.ACTION, null, 0, Component.literal(m.name()), Component.translatable("screen.guidingwind.atlas.row", dist).getString(),
                    new ItemStack(Items.MAP), "", () -> PacketDistributor.sendToServer(new com.repit.guidingwind.network.AtlasRoutePayload(id)), "", null, -1));
        }
    }

    /** View centre (world x, z) and zoom (pixels per block); the map is painted again when the page opens or the player went far. */
    static double atlasX, atlasZ, atlasZoom = 1;

    static BlockPos atlasBuiltAt;

    static boolean atlasShown;

    /** The map replaces the list when Surveyor knows terrain here; otherwise the list of landmarks stays. */
    boolean atlasMode() {
        if (!com.repit.guidingwind.client.AtlasMap.available() || minecraft.player == null) return false;
        BlockPos here = minecraft.player.blockPosition();
        if (atlasBuiltAt == null || atlasBuiltAt.distManhattan(here) > 96) {
            atlasShown = com.repit.guidingwind.client.AtlasMap.build(minecraft.level, here);
            atlasBuiltAt = here;
            atlasX = here.getX();
            atlasZ = here.getZ();
        }
        return atlasShown;
    }

    /** The explored land in the book's inks; landmarks as red marks (hover: name, click: the wind takes you there); you, a cross. */
    void drawAtlas(GuiGraphics g, int mouseX, int mouseY) {
        int bottom = footerTop(), cx = listX + listW / 2, cy = (listY + bottom) / 2;
        g.enableScissor(listX, listY, listX + listW, bottom);
        // Antique Atlas's own hand-drawn tiles when it is installed; else Surveyor's terrain in the book's inks.
        if (!com.repit.guidingwind.client.AtlasMap.drawTiles(g, minecraft.level, atlasX, atlasZ, atlasZoom, cx, cy, listW, bottom - listY)) {
            var pose = g.pose();
            pose.pushPose();
            pose.translate(cx - (atlasX - com.repit.guidingwind.client.AtlasMap.originX) * atlasZoom, cy - (atlasZ - com.repit.guidingwind.client.AtlasMap.originZ) * atlasZoom, 0);
            pose.scale((float) atlasZoom, (float) atlasZoom, 1);
            int s = com.repit.guidingwind.client.AtlasMap.SIZE;
            g.blit(com.repit.guidingwind.client.AtlasMap.TEXTURE, 0, 0, 0, 0, s, s, s, s);
            pose.popPose();
        }
        Component tip = null;
        for (var m : book.atlas) {
            int sx = cx + (int) Math.round((m.pos().getX() + 0.5 - atlasX) * atlasZoom), sy = cy + (int) Math.round((m.pos().getZ() + 0.5 - atlasZ) * atlasZoom);
            if (sx < listX || sx >= listX + listW || sy < listY || sy >= bottom) continue;
            boolean hover = Math.abs(mouseX - sx) <= 3 && Math.abs(mouseY - sy) <= 3;
            g.fill(sx - 2, sy - 1, sx + 3, sy + 2, hover ? INK : INK_RED); // a little wax mark
            g.fill(sx - 1, sy - 2, sx + 2, sy + 3, hover ? INK : INK_RED);
            String id = m.id();
            book.hits.add(new Hit(sx - 3, sy - 3, sx + 4, sy + 4, () -> {
                PacketDistributor.sendToServer(new com.repit.guidingwind.network.AtlasRoutePayload(id));
                book.onClose();
            }, m.name()));
            if (hover) tip = Component.literal(m.name());
        }
        var p = minecraft.player;
        if (p != null) { // you are here
            int px = cx + (int) Math.round((p.getX() - atlasX) * atlasZoom), py = cy + (int) Math.round((p.getZ() - atlasZ) * atlasZoom);
            g.fill(px - 3, py, px + 4, py + 1, INK);
            g.fill(px, py - 3, px + 1, py + 4, INK);
        }
        g.disableScissor();
        boolean aa = net.neoforged.fml.ModList.get().isLoaded("antique_atlas");
        pageFooter(g, Component.translatable("screen.guidingwind.atlas.hint").getString(), aa ? Component.translatable("screen.guidingwind.atlas.open").getString() : null,
                Style.WAX, aa ? com.repit.guidingwind.client.AtlasMap::openAtlas : null, mouseX, mouseY);
        if (tip != null) g.renderTooltip(font, tip, mouseX, mouseY);
    }

    @Override
    void draw(GuiGraphics g, int mouseX, int mouseY) {
        if (atlasMode()) {
            drawAbout(g, mouseX, mouseY);
            drawAtlas(g, mouseX, mouseY);
        } else super.draw(g, mouseX, mouseY);
    }

    @Override
    void opened() {
        atlasBuiltAt = null; // the map is painted again when its page opens
    }

    @Override
    boolean key(int key) {
        return !atlasMode() && super.key(key);
    }

    @Override
    boolean searchable() {
        return !atlasMode();
    }

    @Override
    String emptyKey() {
        return ModList.get().isLoaded("surveyor") ? "screen.guidingwind.atlas.empty" : "screen.guidingwind.atlas.missing";
    }

    @Override
    boolean clicked(double mx, double my, int button) {
        return atlasMode() ? inList(mx, my) : super.clicked(mx, my, button); // the map: its marks are areas of their own, the rest is for dragging
    }

    @Override
    boolean dragged(double mx, double my, double dx, double dy) {
        if (!atlasMode()) return super.dragged(mx, my, dx, dy);
        if (!inList(mx, my)) return false;
        atlasX -= dx / atlasZoom;
        atlasZ -= dy / atlasZoom;
        return true;
    }

    @Override
    void scrolled(double mx, double my, double sy) {
        if (atlasMode()) atlasZoom = Mth.clamp(atlasZoom * (sy > 0 ? 1.2 : 1 / 1.2), 0.35, 4);
        else super.scrolled(mx, my, sy);
    }
}
