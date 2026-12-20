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

/** The cave around the player as a paper drawing, and the way out. */
final class CavePage extends BookPage {
    CavePage(CompassScreen book, Category chapter) {
        super(book, chapter);
    }

    /** Wall cells of the cave around the player, relative to the eyes (x, y, z triples), sampled once per opening. */
    float[] caveDots;

    int caveDotCount;

    static double caveYaw = 0.6, cavePitch = 0.6, caveZoom = 3.5;

    static final int CAVE_R = 14, CAVE_MAX = 7000;

    /**
     * Survey: solid blocks touching air (the walls), below the surface of their column, around the player.
     * Read once from the client's own chunks when the map is opened: no packet, no server cost.
     */
    void surveyCave() {
        var level = minecraft.level;
        var p = minecraft.player;
        caveDots = new float[CAVE_MAX * 3];
        caveDotCount = 0;
        if (level == null || p == null) return;
        var eye = net.minecraft.core.BlockPos.containing(p.getEyePosition());
        var m = new net.minecraft.core.BlockPos.MutableBlockPos();
        var n = new net.minecraft.core.BlockPos.MutableBlockPos();
        int step = 1, count = 0;
        for (int pass = 0; pass < 2; pass++) { // second pass with a coarser step if the first one overflowed
            count = 0;
            for (int dx = -CAVE_R; dx <= CAVE_R; dx += step) for (int dz = -CAVE_R; dz <= CAVE_R; dz += step) {
                int surface = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, eye.getX() + dx, eye.getZ() + dz) - 2;
                for (int dy = -10; dy <= 8; dy += step) {
                    m.set(eye.getX() + dx, eye.getY() + dy, eye.getZ() + dz);
                    if (m.getY() >= surface || level.getBlockState(m).isAir()) continue;
                    boolean wall = false;
                    for (var d : net.minecraft.core.Direction.values()) { n.setWithOffset(m, d); if (level.getBlockState(n).isAir()) { wall = true; break; } }
                    if (!wall) continue;
                    if (count < CAVE_MAX) { caveDots[count * 3] = dx; caveDots[count * 3 + 1] = dy; caveDots[count * 3 + 2] = dz; }
                    count++;
                }
            }
            if (count <= CAVE_MAX) break;
            step = 2;
        }
        caveDotCount = Math.min(count, CAVE_MAX);
    }

    /**
     * The cave as a paper drawing: every wall cell an ink dot, darker when near the viewer, lighter far
     * away (aerial perspective on parchment); the fireflies' path in red ink; the player a red cross.
     * Drag to turn, scroll to zoom.
     */
    void drawCaveMap(GuiGraphics g, int mouseX, int mouseY) {
        if (caveDots == null) surveyCave();
        // Survival and the cave map share one page: the way out first, the drawing of the cave under it.
        String out = fit(Component.translatable("screen.guidingwind.special.exit_cave").getString(), listW - 2 * BTN_PAD);
        button(g, listX + (listW - buttonW(out, Style.WAX)) / 2, listY, out, Style.WAX, mouseX, mouseY, () -> {
            com.repit.guidingwind.client.WindGuide.startExit();
            book.onClose();
        });
        int top = listY + BTN_H + 2 * GAP;
        g.enableScissor(listX, top, listX + listW, footerTop());
        int cx = listX + listW / 2, cy = (top + footerTop()) / 2;
        double cyaw = Math.cos(caveYaw), syaw = Math.sin(caveYaw), cp = Math.cos(cavePitch), sp = Math.sin(cavePitch);
        for (int i = 0; i < caveDotCount; i++) {
            double x = caveDots[i * 3], y = caveDots[i * 3 + 1], z = caveDots[i * 3 + 2];
            double rx = x * cyaw - z * syaw, rz = x * syaw + z * cyaw; // turn around the vertical
            double sy = y * cp - rz * sp, depth = y * sp + rz * cp; // tilt toward the viewer
            int px = cx + (int) Math.round(rx * caveZoom), py = cy - (int) Math.round(sy * caveZoom);
            float k = (float) Mth.clamp(0.5 + depth / (CAVE_R * 2.5), 0, 1); // 1 = near
            int a = (int) (40 + 150 * k);
            int s = caveZoom > 5 && k > 0.6 ? 2 : 1;
            g.fill(px, py, px + s, py + s, (a << 24) | 0x3B2414);
        }
        var trail = com.repit.guidingwind.client.WindField.trail();
        var pl = minecraft.player;
        if (trail != null && pl != null) { // the fireflies' way, as a dotted red ink line
            double ex = pl.getEyePosition().x, ey = pl.getEyePosition().y, ez = pl.getEyePosition().z;
            for (int i = 0; i + 1 < trail.length; i++) for (int t = 0; t < 4; t++) {
                double f = t / 4.0;
                double x = trail[i].x + (trail[i + 1].x - trail[i].x) * f - ex, y = trail[i].y + (trail[i + 1].y - trail[i].y) * f - ey, z = trail[i].z + (trail[i + 1].z - trail[i].z) * f - ez;
                double rx = x * cyaw - z * syaw, rz = x * syaw + z * cyaw, sy = y * cp - rz * sp;
                int px = cx + (int) Math.round(rx * caveZoom), py = cy - (int) Math.round(sy * caveZoom);
                g.fill(px, py, px + 2, py + 2, INK_RED);
            }
        }
        g.fill(cx - 3, cy, cx + 4, cy + 1, INK_RED); // you are here
        g.fill(cx, cy - 3, cx + 1, cy + 4, INK_RED);
        g.disableScissor();
        Component hint = Component.translatable(caveDotCount == 0 ? "screen.guidingwind.cave_map.empty" : "screen.guidingwind.cave_map.hint");
        pageFooter(g, hint.getString(), null, Style.LINK, null, mouseX, mouseY);
    }

    @Override
    void draw(GuiGraphics g, int mouseX, int mouseY) {
        drawAbout(g, mouseX, mouseY);
        drawCaveMap(g, mouseX, mouseY);
    }

    @Override
    boolean searchable() {
        return false;
    }

    @Override
    boolean dragged(double mx, double my, double dx, double dy) {
        if (!inList(mx, my)) return false;
        caveYaw += dx * 0.02;
        cavePitch = Mth.clamp(cavePitch + dy * 0.01, 0.15, 1.4);
        return true;
    }

    @Override
    void scrolled(double mx, double my, double sy) {
        caveZoom = Mth.clamp(caveZoom * (sy > 0 ? 1.15 : 1 / 1.15), 1.5, 9);
    }
}
