package com.repit.guidingwind.client.screen;

import static com.repit.guidingwind.client.screen.Ink.*;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.repit.guidingwind.client.SafeDraw;
import com.repit.guidingwind.client.screen.CompassScreen.*;
import com.repit.guidingwind.network.*;
import com.repit.guidingwind.target.CompassTarget;
import com.repit.guidingwind.value.BiomePreview;
import com.repit.guidingwind.value.StructurePreview;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.*;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.opengl.GL11;

/** The 3D view of a structure or a biome: its blocks, a lock when it was never visited, a porthole on the sea. */
public final class PreviewView extends BookPage {
    /** The group shown (one by one, what it holds), null for a single thing; and what is drawn. */
    private static CompassTarget group;

    private static String previewFor;
    private static List<Long> previewVoxels;
    /** Not visited yet: drawn as a black silhouette with a lock (no spoilers), until paid for. */
    private static boolean previewLocked;
    /** Emeralds to reveal it (server config). */
    private static int previewCost;

    /** Going through the list quickly asks for nothing: only the line where one stops for a moment is drawn. */
    private static final long PAUSE = 150;

    private static long askAt;
    /** The last views received, so that comparing two places is immediate; forgotten when the book is opened again. */
    private record Answer(List<Long> voxels, boolean locked, int cost) {}

    private static final Map<String, Answer> SEEN = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Answer> e) {
            return size() > 12;
        }
    };

    /** What a group holds, the one shown, when it was shown, and how many times it changed by itself. */
    private static List<String> members = List.of();

    private static int member, turns;
    private static long memberSince;
    private static final int MEMBER_MS = 5000, MAX_TURNS = 8;

    PreviewView(BookPage page) {
        super(page.book, page.chapter);
    }

    /** The book was opened again: places may have been visited since. */
    static void forget() {
        SEEN.clear();
        clear();
    }

    private static void clear() {
        group = null;
        previewFor = null;
        previewVoxels = null;
        members = List.of();
        member = turns = 0;
        askAt = 0;
    }

    void show(CompassTarget target) {
        clear();
        if (target == null) return;
        if (target.kind().isTag()) {
            group = target;
            askAt = System.currentTimeMillis() + PAUSE;
        } else see((target.kind().isBiome() ? BiomePreview.PREFIX : "") + target.id());
    }

    /** A single thing, by the name the server knows its preview by. */
    void show(String id) {
        clear();
        if (id != null) see(id);
    }

    /** The server answered that there is nothing to draw. */
    static boolean nothing() {
        return previewVoxels != null && previewVoxels.isEmpty();
    }

    private static void see(String id) {
        previewFor = id;
        previewTurn = 0;
        previewPitch = 0.55;
        previewZoom = 1;
        memberSince = 0;
        Answer a = SEEN.get(id);
        previewVoxels = a == null ? null : a.voxels();
        if (a != null) {
            previewLocked = a.locked();
            previewCost = a.cost();
        }
        askAt = a == null ? System.currentTimeMillis() + PAUSE : 0;
    }

    /** Network: the server sent the blocks of the structure asked for. */
    public static void onPreview(String id, List<Long> voxels, boolean locked, int revealCost) {
        SEEN.put(id, new Answer(voxels, locked, revealCost));
        if (id.equals(previewFor)) {
            previewVoxels = voxels;
            previewLocked = locked;
            previewCost = revealCost;
        }
    }

    /** Network: what a group holds. */
    public static void onMembers(CompassTarget of, List<String> ids) {
        if (!of.equals(group)) return;
        members = ids;
        member = 0;
        if (ids.isEmpty()) previewVoxels = List.of();
        else see(ids.get(0));
    }

    private void turnTo(int i, boolean alone) {
        member = Math.floorMod(i, members.size());
        turns = alone ? turns + 1 : MAX_TURNS; // chosen by hand: it stays
        see(members.get(member));
    }

    private static Component nameOf(String id) {
        boolean biome = id.startsWith(BiomePreview.PREFIX);
        return new CompassTarget(
                        biome ? CompassTarget.Kind.BIOME : CompassTarget.Kind.STRUCTURE,
                        ResourceLocation.parse(biome ? id.substring(BiomePreview.PREFIX.length()) : id))
                .displayName();
    }

    /** The right page of the book, where the frame is. */
    @Override
    void place(int bx, int by) {
        listX = bx + 170;
        listW = FRAME_W;
    }

    @Override
    void draw(GuiGraphics g, int mouseX, int mouseY) {}

    /** In the frame of the page, between these two lines; a group keeps the last one for its arrows. */
    void draw(GuiGraphics graphics, int top, int bottom, int mouseX, int mouseY) {
        place(book.left(), 0);
        long now = System.currentTimeMillis();
        if (askAt != 0 && now >= askAt) {
            askAt = 0;
            if (previewFor != null)
                PacketDistributor.sendToServer(new StructurePreviewPayload(previewFor, List.of(), false, 0));
            else PacketDistributor.sendToServer(new GroupMembersPayload(group, List.of()));
        }
        if (previewVoxels != null && memberSince == 0) memberSince = now;
        boolean over = mouseX >= listX && mouseX < listX + listW && mouseY >= top && mouseY < bottom;
        if (members.size() > 1
                && moves()
                && turns < MAX_TURNS
                && memberSince != 0
                && now - memberSince > MEMBER_MS
                && !over) turnTo(member + 1, true);
        drawStructurePreview(graphics, top, members.size() > 1 ? bottom - 16 : bottom, mouseX, mouseY);
        if (members.size() > 1) { // which one of the group, and the two arrows
            int y = bottom - 16;
            graphics.fill(listX, y, listX + listW, y + 1, RULE);
            String count = (member + 1) + "/" + members.size();
            arrow(graphics, "\u2039", listX + 2, y, "screen.guidingwind.group.previous", member - 1, mouseX, mouseY);
            arrow(
                    graphics,
                    "\u203A",
                    listX + listW - 18,
                    y,
                    "screen.guidingwind.group.next",
                    member + 1,
                    mouseX,
                    mouseY);
            int room = listW - 38 - font.width(count);
            String n = nameOf(members.get(member)).getString();
            slide(graphics, n, listX + 17 + Math.max(0, room - font.width(n)) / 2, y + 3, room, INK, true);
            graphics.drawString(font, count, listX + listW - 18 - font.width(count), y + 3, INK_SOFT, false);
        }
    }

    private void arrow(GuiGraphics graphics, String sign, int x, int y, String key, int to, int mouseX, int mouseY) {
        boolean hover = !book.menuOpen() && mouseX >= x && mouseX < x + 16 && mouseY >= y && mouseY < y + 16;
        raised(graphics, x + 1, y + 1, x + 15, y + 13, STRIP, hover);
        graphics.drawString(font, sign, x + 6, y + 3, hover ? INK_RED : INK, false);
        book.hits.add(new Hit(
                x,
                y,
                x + 16,
                y + 16,
                () -> turnTo(to, false),
                Component.translatable(key).getString()));
    }

    void turn(double dx, double dy) {
        previewTurn += dx * 0.02;
        previewPitch = Mth.clamp(previewPitch + dy * 0.01, -0.2, 1.4);
    }

    void zoom(double sy) {
        previewZoom = Mth.clamp(previewZoom * (sy > 0 ? 1.15 : 1 / 1.15), 0.5, 8);
    }

    /** Viewer's turn (added to the slow spin), tilt and zoom: drag to turn, scroll to zoom. */
    static double previewTurn, previewPitch = 0.55, previewZoom = 1;

    /** What the blocks take in space (in cells of {@code cell} blocks), and how they ask to be seen. */
    private record Shape(int minX, int minY, int minZ, int maxX, int maxY, int maxZ, int cell, long view) {
        static Shape of(List<Long> voxels) {
            int minX = 255, minY = 255, minZ = 255, maxX = 0, maxY = 0, maxZ = 0;
            for (long packed : voxels) {
                if (packed < 0) continue;
                int x = (int) (packed & 255), y = (int) (packed >> 8 & 255), z = (int) (packed >> 16 & 255);
                minX = Math.min(minX, x);
                maxX = Math.max(maxX, x);
                minY = Math.min(minY, y);
                maxY = Math.max(maxY, y);
                minZ = Math.min(minZ, z);
                maxZ = Math.max(maxZ, z);
            }
            long first = voxels.get(0); // a low-resolution model starts with the size of its cells
            int cell = first < 0 && first > -100 ? (int) -first : 1;
            return new Shape(minX, minY, minZ, maxX, maxY, maxZ, cell, voxels.get(voxels.size() - 1));
        }

        /** A cave: seen through its window, from the left, a little upward. */
        boolean cave() {
            return view == BiomePreview.FIXED_VIEW;
        }

        /** A slice of sea: flat, from the side, filling the frame. */
        boolean sea() {
            return view == BiomePreview.SIDE_VIEW;
        }

        /** Only the volumes could be drawn. */
        boolean sketchy() {
            return view == StructurePreview.SILHOUETTE;
        }

        double size() {
            return cell * Math.max(1, Math.max(maxX - minX, Math.max(maxY - minY, maxZ - minZ)));
        }
    }

    /** The structure's start piece as coloured ink dots turning slowly, or its silhouette when it was never visited. */
    private void drawStructurePreview(GuiGraphics graphics, int top, int bottom, int mouseX, int mouseY) {
        int cx = listX + listW / 2, cy = (top + bottom) / 2;
        var voxels = previewVoxels;
        if (voxels == null || voxels.isEmpty()) {
            drawNoBlocks(graphics, cy);
            return;
        }
        Shape shape = Shape.of(voxels);
        graphics.enableScissor(listX, top, listX + listW, bottom);
        if (shape.sea())
            graphics.fillGradient(
                    listX,
                    top,
                    listX + listW,
                    bottom,
                    previewLocked ? 0xFF2A2420 : 0xFF4A9AD8,
                    previewLocked ? 0xFF15110F : 0xFF0B2A55); // the sea behind
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate(cx, shape.sea() ? bottom - PORTHOLE : cy, 150); // a sea slice rests on the porthole's bottom
        aim(pose, shape, bottom - top);
        graphics.flush(); // the page's text first: the silhouette colour must touch only the blocks
        if (previewLocked || shape.sketchy()) RenderSystem.setShaderColor(0.08f, 0.06f, 0.05f, 1); // an ink silhouette
        drawBlocks(pose, voxels, shape);
        RenderSystem.setShaderColor(1, 1, 1, 1);
        pose.popPose();
        // Forget the preview's depth: what the page draws next (lock, reveal button) must stay in front of it.
        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
        graphics.disableScissor();
        // the sea is seen through a ship's porthole
        if (shape.sea()) drawPorthole(graphics, listX, top, listX + listW, bottom);
        if (shape.sketchy()) { // a silhouette only: say so, in soft ink at the bottom of the view
            var lines = font.split(Component.translatable("screen.guidingwind.preview.silhouette"), listW - 8);
            drawLines(graphics, lines, bottom - 4 - lines.size() * 10);
        }
        if (previewLocked) {
            drawLock(graphics, cx, bottom - top < 90 ? top + 18 : cy);
            drawReveal(graphics, bottom - BTN_H - 2 * GAP - (shape.sea() ? PORTHOLE : 0), mouseX, mouseY);
        }
    }

    /** Still waiting for the server, or nothing could be drawn. */
    private void drawNoBlocks(GuiGraphics graphics, int cy) {
        boolean biome = previewFor != null && previewFor.startsWith(BiomePreview.PREFIX);
        Component text = Component.translatable(
                previewVoxels == null
                        ? "screen.guidingwind.preview.loading"
                        : biome ? "screen.guidingwind.preview.none_biome" : "screen.guidingwind.preview.none");
        drawLines(graphics, font.split(text, listW - 8), cy - 10);
    }

    private void drawLines(GuiGraphics graphics, List<FormattedCharSequence> lines, int y) {
        for (int i = 0; i < lines.size(); i++)
            graphics.drawString(font, lines.get(i), listX + 4, y + i * 10, INK_SOFT, false);
    }

    /** Turns and scales the pose so that the blocks' own places can be used, in a frame this high. */
    private void aim(PoseStack pose, Shape shape, int height) {
        int cell = shape.cell;
        // A sea slice shows its whole width (no zooming out past that), its sandy floor resting on the frame's bottom.
        double scale = shape.sea()
                ? (listW - 2 * PORTHOLE)
                        / (double) (cell * (shape.maxX - shape.minX + 1))
                        * 1.25
                        * Math.max(1, previewZoom)
                : Math.min(86, height * 0.82) / shape.size() * previewZoom; // a little closer than the whole window
        double yaw = (moves() ? System.currentTimeMillis() % 16000L : 2000) / 16000.0 * Math.PI * 2 + previewTurn;
        double pitch = previewPitch;
        if (shape.sea()) yaw = pitch = 0;
        else if (shape.cave()) {
            yaw = 0.55 + previewTurn;
            pitch = previewPitch - 0.8;
        }
        pose.scale((float) scale, (float) -scale, (float) scale);
        pose.mulPose(Axis.XP.rotation((float) pitch));
        pose.mulPose(Axis.YP.rotation((float) yaw));
        double ox = (shape.minX + shape.maxX) / 2.0,
                oy = (shape.minY + shape.maxY) / 2.0,
                oz = (shape.minZ + shape.maxZ) / 2.0;
        pose.translate(-(ox + 0.5) * cell, shape.sea() ? -shape.minY * cell : -(oy + 0.5) * cell, -(oz + 0.5) * cell);
        pose.scale(cell, cell, cell);
    }

    /**
     * Real blocks with their textures, built once into a mesh (cheap to draw every frame); then the liquids, the blocks
     * drawn by a block-entity renderer and the creatures: few, drawn each frame.
     */
    private void drawBlocks(PoseStack pose, List<Long> voxels, Shape shape) {
        PreviewMesh.draw(voxels, pose);
        Lighting.setupFor3DItems();
        var dispatcher = minecraft.getBlockRenderer();
        var buffers = minecraft.renderBuffers().bufferSource();
        for (long voxel : voxels) {
            if (voxel < 0) continue;
            var state = Block.stateById((int) (voxel >>> 24));
            boolean liquid = state.getBlock() instanceof LiquidBlock;
            if (!liquid && state.getRenderShape() != RenderShape.ENTITYBLOCK_ANIMATED) continue;
            pose.pushPose();
            pose.translate(voxel & 255, voxel >> 8 & 255, voxel >> 16 & 255);
            if (liquid) waterTop(pose, buffers, state); // liquids have no block model
            else if (!SafeDraw.failed(state.getBlock()))
                SafeDraw.draw(
                        pose,
                        state.getBlock(),
                        () -> dispatcher.renderSingleBlock(
                                state, pose, buffers, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY));
            pose.popPose();
        }
        PreviewMesh.drawCreatures(voxels, pose, buffers, shape.minX, shape.maxX);
        buffers.endBatch();
    }

    /** The button that shows a place never visited, for some emeralds. */
    private void drawReveal(GuiGraphics graphics, int y, int mouseX, int mouseY) {
        String reveal = Component.translatable("screen.guidingwind.preview.reveal", previewCost)
                .getString();
        int w = font.width(reveal) + 28, x = listX + (listW - w) / 2;
        var player = minecraft.player;
        boolean rich = player != null
                && (player.getAbilities().instabuild || player.getInventory().countItem(Items.EMERALD) >= previewCost);
        String id = previewFor;
        Runnable pay = () -> {
            previewVoxels = null;
            SEEN.remove(id);
            PacketDistributor.sendToServer(new RevealPreviewPayload(id));
        };
        graphics.pose().pushPose();
        graphics.pose().translate(0, 0, 300); // in front of the blocks
        book.button(graphics, x, y, w, "", rich ? Style.WAX : Style.LOCKED, mouseX, mouseY, rich ? pay : null);
        graphics.drawString(font, reveal, x + 6, y + 4, CREAM, false);
        graphics.renderItem(new ItemStack(Items.EMERALD), x + w - 19, y);
        graphics.pose().popPose();
        Component say = Component.translatable("screen.guidingwind.preview.reveal.say", previewCost);
        book.hits.add(new Hit(x, y, x + w, y + BTN_H, book.hits.removeLast().action(), say.getString()));
        if (!book.menuOpen() && mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + BTN_H)
            book.tooltip(List.of(say));
    }

    /** The top of a water (or lava) block in a preview: its still texture, tinted and see-through, a little below the rim. */
    static void waterTop(PoseStack pose, MultiBufferSource buffers, BlockState state) {
        boolean lava = state.getFluidState().is(FluidTags.LAVA);
        var sprite = Minecraft.getInstance()
                .getTextureAtlas(InventoryMenu.BLOCK_ATLAS)
                .apply(ResourceLocation.withDefaultNamespace(lava ? "block/lava_still" : "block/water_still"));
        int color = lava ? 0xFFFFFFFF : 0xB03F76E4;
        var vc = buffers.getBuffer(RenderType.translucent());
        var last = pose.last();
        float y = 0.875f;
        float[][] corners = {{0, 0}, {0, 1}, {1, 1}, {1, 0}};
        for (float[] c : corners)
            vc.addVertex(last.pose(), c[0], y, c[1])
                    .setColor(color)
                    .setUv(sprite.getU(c[0]), sprite.getV(c[1]))
                    .setOverlay(OverlayTexture.NO_OVERLAY)
                    .setLight(LightTexture.FULL_BRIGHT)
                    .setNormal(last, 0, 1, 0);
    }

    /** Width of the porthole's iron band around a sea view, in GUI pixels. */
    static final int PORTHOLE = 7;

    /**
     * A square ship's porthole around the sea view, in pixel art: a riveted iron band (lit from the top left), a few rust
     * spots, rounded window corners, a dark rim and a faint glint on the glass. Drawn pixel by pixel in the GUI's own
     * pixels; about two thousand small quads, nothing to load.
     */
    static void drawPorthole(GuiGraphics graphics, int x0, int y0, int x1, int y1) {
        final int thick = PORTHOLE, R = 6; // band width, window corner radius
        int ix0 = x0 + thick, iy0 = y0 + thick, ix1 = x1 - thick, iy1 = y1 - thick;
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate(0, 0, 300);
        for (int y = y0; y < y1; y++)
            for (int x = x0; x < x1; x++) {
                int w = window(x, y, ix0, iy0, ix1, iy1, R);
                if (w == 2) continue; // glass: the sea shows
                int col;
                int dOut = Math.min(Math.min(x - x0, x1 - 1 - x), Math.min(y - y0, y1 - 1 - y));
                if (dOut == 0) col = 0xFF1B1D22; // outer outline
                else if (w == 1) col = 0xFF14161A; // the window's dark rim
                else if (dOut == 1 && (x - x0 == 1 || y - y0 == 1)) col = 0xFFC4CAD3; // highlight, top and left
                else if (dOut == 1) col = 0xFF3A3E46; // shadow, bottom and right
                else {
                    boolean lit = (x - x0) + (y - y0) < (x1 - x) + (y1 - y);
                    col = lit ? 0xFF7F8691 : 0xFF5E646E;
                    int h = (x * 73856093) ^ (y * 19349663);
                    if ((h >>> 8 & 63) == 0) col = 0xFF8A5530; // rust
                    else if ((h >>> 8 & 63) == 1) col = 0xFF6B3D22;
                }
                graphics.fill(x, y, x + 1, y + 1, col);
            }
        // Copper rivets in the middle of the band, evenly spaced, and one in each corner.
        int[][] rivet = {
            {0xFFF0B27A, 0xFFE09858, 0xFFB46A34},
            {0xFFE09858, 0xFFB46A34, 0xFF7A4020},
            {0xFFB46A34, 0xFF7A4020, 0xFF4E2812}
        };
        int middle = thick / 2;
        List<int[]> spots = new ArrayList<>();
        int nx = Math.max(2, (x1 - x0) / 26), ny = Math.max(2, (y1 - y0) / 26);
        for (int i = 0; i <= nx; i++) {
            int x = x0 + middle + (x1 - x0 - 2 * middle - 1) * i / nx;
            spots.add(new int[] {x, y0 + middle});
            spots.add(new int[] {x, y1 - 1 - middle});
        }
        for (int i = 1; i < ny; i++) {
            int y = y0 + middle + (y1 - y0 - 2 * middle - 1) * i / ny;
            spots.add(new int[] {x0 + middle, y});
            spots.add(new int[] {x1 - 1 - middle, y});
        }
        for (int[] s : spots)
            for (int r = 0; r < 3; r++)
                for (int c = 0; c < 3; c++) graphics.fill(s[0] - 1 + c, s[1] - 1 + r, s[0] + c, s[1] + r, rivet[r][c]);
        // A faint glint across the glass, top left.
        for (int i = 0; i < 10; i++) {
            graphics.fill(ix0 + 4 + i, iy0 + 13 - i, ix0 + 6 + i, iy0 + 14 - i, 0x30FFFFFF);
            graphics.fill(ix0 + 9 + i, iy0 + 13 - i, ix0 + 10 + i, iy0 + 14 - i, 0x20FFFFFF);
        }
        pose.popPose();
    }

    /** 2: inside the porthole's window; 1: the window's rim pixel; 0: the iron band. Rounded window corners. */
    static int window(int x, int y, int ix0, int iy0, int ix1, int iy1, int r) {
        if (x < ix0 - 1 || x > ix1 || y < iy0 - 1 || y > iy1) return 0;
        int dx = Math.max(Math.max(ix0 + r - x, x - (ix1 - 1 - r)), 0),
                dy = Math.max(Math.max(iy0 + r - y, y - (iy1 - 1 - r)), 0);
        double d = Math.sqrt(dx * dx + dy * dy);
        boolean inner = x >= ix0 && x < ix1 && y >= iy0 && y < iy1 && d <= r;
        if (inner) return 2;
        return d <= r + 1 ? 1 : 0;
    }

    /** Padlock pixel art (steel, dark outline, brass keyhole), one letter per pixel: k outline, w/l/m/d light to dark steel, g/G brass. */
    static final String[] LOCK = {
        "...kkkkkkkk...",
        "..kmllllllmk..",
        "..kmkkkkkkdk..",
        "..kmk....kdk..",
        "..kmk....kdk..",
        "..kmk....kdk..",
        "..kmk....kdk..",
        "kkkkkkkkkkkkkk",
        "kwllllllllllmk",
        "klmmmmmmmmmmdk",
        "klmmmmkkmmmddk",
        "klmmmkwgkmmddk",
        "klmmmkggkkmddk",
        "klmmmkgGkmmddk",
        "klmmmkwGkmmddk",
        "klmmmmkkmmmddk",
        "kddddddddddddk",
        "kkkkkkkkkkkkkk"
    };

    /** The padlock over a structure not visited yet, like a locked character in a fighting game. */
    void drawLock(GuiGraphics graphics, int cx, int cy) {
        int unit = 1, x0 = cx - LOCK[0].length() * unit / 2, y0 = cy - LOCK.length * unit / 2;
        graphics.pose().pushPose();
        graphics.pose().translate(0, 0, 400); // above the blocks
        for (int line = 0; line < LOCK.length; line++)
            for (int column = 0; column < LOCK[line].length(); column++) {
                int col =
                        switch (LOCK[line].charAt(column)) {
                            case 'k' -> 0xFF2A2433;
                            case 'w' -> 0xFFF0F0F2;
                            case 'l' -> 0xFFB4B4BC;
                            case 'm' -> 0xFF86868F;
                            case 'd' -> 0xFF5A5A64;
                            case 'g' -> 0xFFD9BC66;
                            case 'G' -> 0xFF9A7A32;
                            default -> 0;
                        };
                if (col != 0)
                    graphics.fill(
                            x0 + column * unit,
                            y0 + line * unit,
                            x0 + (column + 1) * unit,
                            y0 + (line + 1) * unit,
                            col);
            }
        graphics.pose().popPose();
    }
}
