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
import net.minecraft.world.level.Level;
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

    /** What a square of the cut is made of. */
    private static final int AIR = 0, ROCK = 1, DEEP_ROCK = 2, WATER = 3, LAVA = 4, UNKNOWN = 5;
    /** Pixels for one block. */
    private static final int CELL = 2;

    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    /** The squares of the cut, column by column from its top line; {@code open}: the sky, and the air joined to the player. */
    private record Ground(int[][] what, boolean[][] open, int high) {
        static final int W = CUT_W / CELL, H = CUT_H / CELL;

        static boolean in(int i, int j) {
            return i >= 0 && j >= 0 && i < W && j < H;
        }

        boolean solid(int i, int j) {
            return what[i][j] == ROCK || what[i][j] == DEEP_ROCK;
        }
    }

    /**
     * Read once from the chunks the client already has, along the way the player looks. Only rock, deep rock, water, lava and the
     * air that is joined to the player are told apart: no ore, no chest, no cave one has not reached.
     */
    private Cut cut() {
        var level = minecraft.level;
        var player = minecraft.player;
        if (level == null || player == null) return new Cut(0, 1, 0, 0, "");
        BlockPos at = BlockPos.containing(player.getEyePosition());
        var look = player.getDirection();
        int here = level.getHeight(Heightmap.Types.WORLD_SURFACE, at.getX(), at.getZ());
        Ground ground = read(level, at, look, topLine(at.getY(), here));
        reach(ground, Ground.W / 2, ground.high - at.getY());
        minecraft.getTextureManager().register(CUT, new DynamicTexture(paint(ground)));
        return new Cut(
                ground.high, CELL, here - at.getY(), level.getMaxLocalRawBrightness(at), look.getSerializedName());
    }

    /** World height of the top line: the surface when it fits, with the player never lower than two thirds. */
    private static int topLine(int eye, int surface) {
        return Math.min(eye + Ground.H * 2 / 3, Math.max(surface + 8, eye + Ground.H / 3));
    }

    private static Ground read(Level level, BlockPos at, Direction look, int high) {
        Ground ground = new Ground(new int[Ground.W][Ground.H], new boolean[Ground.W][Ground.H], high);
        var cursor = new BlockPos.MutableBlockPos();
        for (int i = 0; i < Ground.W; i++) {
            int column = i - Ground.W / 2;
            int x = at.getX() + look.getStepX() * column, z = at.getZ() + look.getStepZ() * column;
            boolean known = level.getChunkSource().hasChunk(x >> 4, z >> 4);
            int surface = known ? level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) : 0;
            for (int j = 0; j < Ground.H; j++) {
                int y = high - j;
                ground.what[i][j] =
                        known && y >= level.getMinBuildHeight() ? kind(level, cursor.set(x, y, z)) : UNKNOWN;
                if (y >= surface && ground.what[i][j] == AIR) ground.open[i][j] = true; // the sky
            }
        }
        return ground;
    }

    private static int kind(Level level, BlockPos pos) {
        var state = level.getBlockState(pos);
        var fluid = state.getFluidState();
        if (fluid.is(FluidTags.WATER)) return WATER;
        if (fluid.is(FluidTags.LAVA)) return LAVA;
        if (state.getCollisionShape(level, pos).isEmpty()) return AIR;
        return pos.getY() < 0 ? DEEP_ROCK : ROCK;
    }

    /** Opens everything joined to the player's square: air, water and lava. */
    private static void reach(Ground ground, int i, int j) {
        if (!Ground.in(i, j)) return;
        ArrayDeque<int[]> next = new ArrayDeque<>();
        next.add(new int[] {i, j});
        ground.open[i][j] = true;
        while (!next.isEmpty()) {
            int[] cell = next.poll();
            for (int[] side : SIDES) {
                int si = cell[0] + side[0], sj = cell[1] + side[1];
                if (!Ground.in(si, sj) || ground.open[si][sj] || ground.solid(si, sj) || ground.what[si][sj] == UNKNOWN)
                    continue;
                ground.open[si][sj] = true;
                next.add(new int[] {si, sj});
            }
        }
    }

    private static NativeImage paint(Ground ground) {
        var img = new NativeImage(CUT_W, CUT_H, true);
        for (int x = 0; x < CUT_W; x++)
            for (int y = 0; y < CUT_H; y++) {
                int i = x / CELL, j = y / CELL;
                if (!Ground.in(i, j)) continue;
                int what = ground.what[i][j];
                // a hollow nobody reached looks like rock
                if (!ground.open[i][j] && what != UNKNOWN) what = ground.high - j < 0 ? DEEP_ROCK : ROCK;
                int argb = ink(what, x, y, (what == ROCK || what == DEEP_ROCK) && meetsOpen(ground, x, y));
                img.setPixelRGBA(x, y, argb & 0xFF00FF00 | (argb & 0xFF) << 16 | argb >> 16 & 0xFF);
            }
        return img;
    }

    /** This pixel touches a square that is open. */
    private static boolean meetsOpen(Ground ground, int x, int y) {
        for (int[] side : SIDES) {
            int i = (x + side[0] + CELL) / CELL - 1, j = (y + side[1] + CELL) / CELL - 1;
            if (Ground.in(i, j) && ground.open[i][j]) return true;
        }
        return false;
    }

    /** The hatching of each kind of ground; {@code edge}: the outline of the rock, where it meets the open. */
    private static int ink(int what, int x, int y, boolean edge) {
        if (edge) return 0xFF2A180C;
        return switch (what) {
            case ROCK -> (x + y) % 4 == 0 ? 0x90604428 : 0x48745636;
            case DEEP_ROCK -> (x + y) % 3 == 0 || (x - y + 300) % 4 == 0 ? 0xB03A2A22 : 0x70584232;
            case WATER -> y % 3 == 0 ? 0xC02F5E78 : 0x80497F98;
            case LAVA -> (x * 7 + y * 3) % 5 == 0 ? 0xE0E08A2C : 0xC0B5441C;
            case UNKNOWN -> (x + y) % 6 == 0 ? 0x30482A12 : 0;
            default -> 0;
        };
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
