package com.repit.guidingwind.client.screen;

import static com.repit.guidingwind.client.screen.Ink.*;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.client.WindField;
import com.repit.guidingwind.client.WindGuide;
import com.repit.guidingwind.client.screen.CompassScreen.*;
import com.repit.guidingwind.network.*;
import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.levelgen.Heightmap;
import org.lwjgl.glfw.GLFW;

/** The cave around the player: where one is and a cut through the rock on the left, the cave itself on the right, and the way out. */
final class CavePage extends SplitPage {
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
        var player = minecraft.player;
        caveDots = new float[CAVE_MAX * 3];
        caveDotCount = 0;
        if (level == null || player == null) return;
        var eye = BlockPos.containing(player.getEyePosition());
        var cursor = new BlockPos.MutableBlockPos();
        var near = new BlockPos.MutableBlockPos();
        int step = 1, count = 0;
        for (int pass = 0; pass < 2; pass++) { // second pass with a coarser step if the first one overflowed
            count = 0;
            for (int dx = -CAVE_R; dx <= CAVE_R; dx += step)
                for (int dz = -CAVE_R; dz <= CAVE_R; dz += step) {
                    int surface = level.getHeight(Heightmap.Types.WORLD_SURFACE, eye.getX() + dx, eye.getZ() + dz) - 2;
                    for (int dy = -10; dy <= 8; dy += step) {
                        cursor.set(eye.getX() + dx, eye.getY() + dy, eye.getZ() + dz);
                        if (cursor.getY() >= surface
                                || level.getBlockState(cursor).isAir()) continue;
                        boolean wall = false;
                        for (var direction : Direction.values()) {
                            near.setWithOffset(cursor, direction);
                            if (level.getBlockState(near).isAir()) {
                                wall = true;
                                break;
                            }
                        }
                        if (!wall) continue;
                        if (count < CAVE_MAX) {
                            caveDots[count * 3] = dx;
                            caveDots[count * 3 + 1] = dy;
                            caveDots[count * 3 + 2] = dz;
                        }
                        count++;
                    }
                }
            if (count <= CAVE_MAX) break;
            step = 2;
        }
        caveDotCount = Math.min(count, CAVE_MAX);
    }

    @Override
    boolean searchable() {
        return false;
    }

    @Override
    void opened() {
        caveDots = null; // surveyed again: the player has moved
        cut = null;
    }

    @Override
    void layout() {}

    @Override
    void draw(GuiGraphics graphics, int mouseX, int mouseY) {
        if (caveDots == null) surveyCave();
        if (cut == null) cut = cut();
        drawWhere(graphics, mouseX, mouseY);
        // The right page: the cave, and the way out.
        band(graphics, rx - 1, ry - 1, rx + RW + 1, ry + 22);
        text(
                graphics,
                Component.translatable(
                        caveDotCount == 0 ? "screen.guidingwind.cave_map.empty" : "screen.guidingwind.cave_map.hint"),
                rx + 2,
                ry + 1,
                RW - 4,
                2,
                CREAM);
        sheet(graphics, rx, top, rx + RW, bottom);
        graphics.enableScissor(rx + 1, top + 1, rx + RW - 1, bottom - 1);
        figure(graphics, figureOf(), rx, top - 5, caveDotCount == 0 ? 0.95f : 0.35f);
        drawCave(graphics, rx + RW / 2, (top + bottom) / 2);
        graphics.disableScissor();
        frame(graphics, rx, top);
        String out =
                Component.translatable("screen.guidingwind.special.exit_cave").getString();
        book.button(graphics, rx, foot, RW - 20, fit(out, RW - 24), Style.WAX, mouseX, mouseY, this::leaveCave);
    }

    private void leaveCave() {
        WindGuide.startExit();
        book.onClose();
    }

    @Override
    boolean key(int key) {
        if (key != GLFW.GLFW_KEY_ENTER && key != GLFW.GLFW_KEY_KP_ENTER) return false;
        leaveCave();
        return true;
    }

    @Override
    boolean clicked(double mx, double my, int button) {
        return false;
    }

    @Override
    void drawView(GuiGraphics g, int mouseX, int mouseY) {}

    @Override
    void leave() {}

    @Override
    void dragView(double dx, double dy) {
        caveYaw += dx * 0.02;
        cavePitch = Mth.clamp(cavePitch + dy * 0.01, 0.15, 1.4);
    }

    @Override
    void scrolled(double mx, double my, double sy) {
        if (inView(mx, my)) caveZoom = Mth.clamp(caveZoom * (sy > 0 ? 1.15 : 1 / 1.15), 1.5, 9);
    }

    /** Every wall cell an ink dot, darker when near the viewer; the fireflies' path in red ink; the player a red cross. */
    private void drawCave(GuiGraphics g, int cx, int cy) {
        Ink.together(g, () -> dots(g, cx, cy));
    }

    private void dots(GuiGraphics graphics, int cx, int cy) {
        double cyaw = Math.cos(caveYaw), syaw = Math.sin(caveYaw), cp = Math.cos(cavePitch), sp = Math.sin(cavePitch);
        for (int i = 0; i < caveDotCount; i++) {
            double x = caveDots[i * 3], y = caveDots[i * 3 + 1], z = caveDots[i * 3 + 2];
            double rx = x * cyaw - z * syaw, rz = x * syaw + z * cyaw; // turn around the vertical
            double sy = y * cp - rz * sp, depth = y * sp + rz * cp; // tilt toward the viewer
            int px = cx + (int) Math.round(rx * caveZoom), py = cy - (int) Math.round(sy * caveZoom);
            float k = (float) Mth.clamp(0.5 + depth / (CAVE_R * 2.5), 0, 1); // 1 = near
            int a = (int) (40 + 150 * k);
            int s = caveZoom > 5 && k > 0.6 ? 2 : 1;
            graphics.fill(px, py, px + s, py + s, (a << 24) | 0x3B2414);
        }
        var trail = WindField.trail();
        var pl = minecraft.player;
        if (trail != null && pl != null) { // the fireflies' way, as a dotted red ink line
            double ex = pl.getEyePosition().x, ey = pl.getEyePosition().y, ez = pl.getEyePosition().z;
            for (int i = 0; i + 1 < trail.length; i++)
                for (int t = 0; t < 4; t++) {
                    double f = t / 4.0;
                    double x = trail[i].x + (trail[i + 1].x - trail[i].x) * f - ex,
                            y = trail[i].y + (trail[i + 1].y - trail[i].y) * f - ey,
                            z = trail[i].z + (trail[i + 1].z - trail[i].z) * f - ez;
                    double rx = x * cyaw - z * syaw, rz = x * syaw + z * cyaw, sy = y * cp - rz * sp;
                    int px = cx + (int) Math.round(rx * caveZoom), py = cy - (int) Math.round(sy * caveZoom);
                    graphics.fill(px, py, px + 2, py + 2, INK_RED);
                }
        }
        graphics.fill(cx - 3, cy, cx + 4, cy + 1, INK_RED); // you are here
        graphics.fill(cx, cy - 3, cx + 1, cy + 4, INK_RED);
    }

    // ------------------------------------------------------------------ the cut, like a geologist's engraving

    private static final ResourceLocation CUT = GuidingWind.id("cave_cut");
    private static final int CUT_W = 110, CUT_H = 102;

    /** A slice of the ground through the player: what was read once, as a picture. {@code high}: world height of its top line. */
    private record Cut(int high, int px, int surface, int light, String way) {}

    private Cut cut;

    /**
     * Read once from the chunks the client already has, along the way the player looks. Only rock, deep rock, water, lava and the
     * air that is joined to the player are told apart: no ore, no chest, no cave one has not reached.
     */
    private Cut cut() {
        var level = minecraft.level;
        var player = minecraft.player;
        var img = new NativeImage(CUT_W, CUT_H, true);
        if (level == null || player == null) return new Cut(0, 1, 0, 0, "");
        BlockPos at = BlockPos.containing(player.getEyePosition());
        var look = player.getDirection();
        int here = level.getHeight(Heightmap.Types.WORLD_SURFACE, at.getX(), at.getZ());
        int px = 2, w = CUT_W / px, h = CUT_H / px;
        int high = Math.min(at.getY() + h * 2 / 3, Math.max(here + 8, at.getY() + h / 3));
        if (here + 8 - at.getY() > h * 2 / 3) high = at.getY() + h * 2 / 3;
        boolean[][] open = new boolean[w][h];
        int[][] what = new int[w][h]; // 0 air, 1 rock, 2 deep rock, 3 water, 4 lava, 5 unknown
        var cursor = new BlockPos.MutableBlockPos();
        for (int i = 0; i < w; i++) {
            int column = i - w / 2, x = at.getX() + look.getStepX() * column, z = at.getZ() + look.getStepZ() * column;
            boolean known = level.getChunkSource().hasChunk(x >> 4, z >> 4);
            int ground = known ? level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) : 0;
            for (int j = 0; j < h; j++) {
                int y = high - j;
                if (!known || y < level.getMinBuildHeight()) {
                    what[i][j] = 5;
                    continue;
                }
                var state = level.getBlockState(cursor.set(x, y, z));
                var f = state.getFluidState();
                what[i][j] = f.is(FluidTags.WATER)
                        ? 3
                        : f.is(FluidTags.LAVA)
                                ? 4
                                : state.getCollisionShape(level, cursor).isEmpty() ? 0 : y < 0 ? 2 : 1;
                if (y >= ground && what[i][j] == 0) open[i][j] = true; // the sky
            }
        }
        ArrayDeque<int[]> next = new ArrayDeque<>();
        int mj = high - at.getY();
        if (mj >= 0 && mj < h) {
            next.add(new int[] {w / 2, mj});
            open[w / 2][mj] = true;
        }
        while (!next.isEmpty()) {
            int[] cell = next.poll();
            for (int[] side : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                int i = cell[0] + side[0], j = cell[1] + side[1];
                if (i < 0
                        || j < 0
                        || i >= w
                        || j >= h
                        || open[i][j]
                        || what[i][j] == 1
                        || what[i][j] == 2
                        || what[i][j] == 5) continue;
                open[i][j] = true;
                next.add(new int[] {i, j});
            }
        }
        for (int i = 0; i < CUT_W; i++)
            for (int j = 0; j < CUT_H; j++) {
                int cellX = i / px, line = j / px;
                if (cellX >= w || line >= h) continue;
                int k = what[cellX][line], y = high - line;
                boolean seen = open[cellX][line];
                if (!seen && (k == 0 || k == 3 || k == 4)) k = y < 0 ? 2 : 1; // a hollow nobody reached looks like rock
                boolean edge = k == 1 || k == 2;
                if (edge) { // the outline of the rock, where it meets the open
                    edge = false;
                    for (int[] o : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                        int c = (i + o[0] + px) / px - 1, e = (j + o[1] + px) / px - 1;
                        if (c >= 0 && e >= 0 && c < w && e < h && open[c][e]) edge = true;
                    }
                }
                int rgba = k == 0
                        ? 0
                        : k == 5
                                ? ((i + j) % 6 == 0 ? 0x30482A12 : 0)
                                : k == 3
                                        ? (j % 3 == 0 ? 0xC02F5E78 : 0x80497F98)
                                        : k == 4
                                                ? (((i * 7 + j * 3) % 5) == 0 ? 0xE0E08A2C : 0xC0B5441C)
                                                : edge
                                                        ? 0xFF2A180C
                                                        : k == 2
                                                                ? ((i + j) % 3 == 0 || (i - j + 300) % 4 == 0
                                                                        ? 0xB03A2A22
                                                                        : 0x70584232)
                                                                : (i + j) % 4 == 0 ? 0x90604428 : 0x48745636;
                img.setPixelRGBA(i, j, rgba & 0xFF00FF00 | (rgba & 0xFF) << 16 | rgba >> 16 & 0xFF);
            }
        minecraft.getTextureManager().register(CUT, new DynamicTexture(img));
        return new Cut(high, px, here - at.getY(), level.getMaxLocalRawBrightness(at), look.getSerializedName());
    }

    /** The left page: depth, light, the way out, and the cut with its heights every 16 blocks. */
    private void drawWhere(GuiGraphics graphics, int mouseX, int mouseY) {
        var player = minecraft.player;
        if (player == null) return;
        int x = listX, y = listY - 13, feet = player.getBlockY();
        var trail = WindField.trail();
        double out = 0;
        if (trail != null) for (int i = 1; i < trail.length; i++) out += trail[i].distanceTo(trail[i - 1]);
        Component[] lines = {
            cut.surface() > 1
                    ? Component.translatable("screen.guidingwind.cave.depth", cut.surface())
                    : Component.translatable("screen.guidingwind.cave.surface"),
            Component.translatable(
                    "screen.guidingwind.cave.light",
                    cut.light(),
                    Component.translatable(
                            cut.light() == 0 ? "screen.guidingwind.cave.danger" : "screen.guidingwind.cave.safe")),
            out > 0
                    ? Component.translatable("screen.guidingwind.cave.out", (int) out)
                    : Component.translatable("screen.guidingwind.cave.no_out")
        };
        sheet(graphics, x - 3, y - 2, x + 132, y + 30);
        for (int i = 0; i < lines.length; i++)
            slide(graphics, lines[i].getString(), x, y + i * 10, 128, i == 0 ? INK : INK_SOFT, true);
        int cx = x + 18, cy = y + 33, px = cut.px();
        sheet(graphics, cx, cy, cx + CUT_W, cy + CUT_H);
        RenderSystem.enableBlend();
        graphics.blit(CUT, cx, cy, 0, 0, CUT_W, CUT_H, CUT_W, CUT_H);
        outline(graphics, cx - 1, cy - 1, cx + CUT_W + 1, cy + CUT_H + 1, INK_SOFT);
        for (int at = Math.floorDiv(cut.high(), 16) * 16;
                at > cut.high() - CUT_H / px;
                at -= 16) { // the scale of heights
            int ly = cy + (cut.high() - at) * px + px - 1;
            if (ly > cy + CUT_H - 4) continue;
            graphics.fill(cx - 4, ly, cx - 1, ly + 1, INK);
            String n = String.valueOf(at);
            graphics.pose().pushPose();
            graphics.pose().translate(cx - 5 - font.width(n) * 0.75f, ly - 3, 0);
            graphics.pose().scale(0.75f, 0.75f, 1);
            graphics.drawString(font, n, 0, 0, at == 0 ? INK_RED : INK, false);
            graphics.pose().popPose();
        }
        int mx = cx + CUT_W / px / 2 * px, my = cy + (cut.high() - feet + 1) * px; // the player, in red, on their feet
        if (my > cy + 6 && my <= cy + CUT_H) {
            graphics.fill(mx - 1, my - 7, mx + 2, my - 4, INK_RED);
            graphics.fill(mx - 2, my - 4, mx + 3, my - 3, INK_RED);
            graphics.fill(mx, my - 4, mx + 1, my - 2, INK_RED);
            graphics.fill(mx - 1, my - 2, mx, my, INK_RED);
            graphics.fill(mx + 1, my - 2, mx + 2, my, INK_RED);
        }
        if (over(mouseX, mouseY, cx, cy, CUT_W, CUT_H))
            book.tooltip(List.of(
                    Component.translatable("screen.guidingwind.cave.cut"),
                    Component.translatable("screen.guidingwind.cave.cut.hint").withStyle(ChatFormatting.GRAY)));
    }
}
