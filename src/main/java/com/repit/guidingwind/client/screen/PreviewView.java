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

/** The 3D view of a structure or a biome: its blocks, a lock when it was never visited, a porthole on the sea. */
public final class PreviewView extends BookPage {
    private final TargetPage page;
    /** The line shown, and what is drawn for it: itself, or one by one what a group holds. */
    private static ListPage.Row row;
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

    PreviewView(TargetPage page) {
        super(page.book, page.chapter);
        this.page = page;
        SEEN.clear();
        row = null;
    }

    /** The right page. */
    @Override
    void place(int bx, int by) {
        listX = bx + 170;
        listY = by + 19;
        listW = 128;
        listH = 160;
    }

    ListPage.Row row() {
        return row;
    }

    void show(ListPage.Row r) {
        if (r == row) return;
        row = r;
        members = List.of();
        member = turns = 0;
        if (r == null) return;
        if (r.target().kind().isTag()) {
            previewFor = null;
            previewVoxels = null;
            askAt = System.currentTimeMillis() + PAUSE;
        } else see((r.target().kind().isBiome() ? com.repit.guidingwind.value.BiomePreview.PREFIX : "") + r.target().id());
    }

    private static void see(String id) {
        previewFor = id;
        previewTurn = 0;
        previewPitch = 0.55;
        previewZoom = 1;
        memberSince = 0;
        Answer a = SEEN.get(id);
        previewVoxels = a == null ? null : a.voxels();
        if (a != null) { previewLocked = a.locked(); previewCost = a.cost(); }
        askAt = a == null ? System.currentTimeMillis() + PAUSE : 0;
    }

    /** Network: the server sent the blocks of the structure asked for. */
    public static void onPreview(String id, List<Long> voxels, boolean locked, int revealCost) {
        SEEN.put(id, new Answer(voxels, locked, revealCost));
        if (id.equals(previewFor)) { previewVoxels = voxels; previewLocked = locked; previewCost = revealCost; }
    }

    /** Network: what a group holds. */
    public static void onMembers(CompassTarget group, List<String> ids) {
        if (row == null || !group.equals(row.target())) return;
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
        boolean biome = id.startsWith(com.repit.guidingwind.value.BiomePreview.PREFIX);
        return new CompassTarget(biome ? CompassTarget.Kind.BIOME : CompassTarget.Kind.STRUCTURE,
                ResourceLocation.parse(biome ? id.substring(com.repit.guidingwind.value.BiomePreview.PREFIX.length()) : id)).displayName();
    }

    private static boolean moves() {
        return com.repit.guidingwind.client.ClientConfig.BOOK_MOTION.get();
    }

    @Override
    void draw(GuiGraphics g, int mouseX, int mouseY) {
        long now = System.currentTimeMillis();
        if (row != null && askAt != 0 && now >= askAt) {
            askAt = 0;
            if (previewFor != null) PacketDistributor.sendToServer(new StructurePreviewPayload(previewFor, List.of(), false, 0));
            else PacketDistributor.sendToServer(new GroupMembersPayload(row.target(), List.of()));
        }
        if (previewVoxels != null && memberSince == 0) memberSince = now;
        if (members.size() > 1 && moves() && turns < MAX_TURNS && memberSince != 0 && now - memberSince > MEMBER_MS && !inList(mouseX, mouseY)) turnTo(member + 1, true);

        int foot = listY + listH - BTN_H; // the buttons' line
        book.gearButton(g, listX + listW - 16, foot, mouseX, mouseY);
        if (row == null) { // nothing chosen yet
            int y = listY + 50;
            for (String key : new String[]{"screen.guidingwind.preview.choose", "screen.guidingwind.preview.keys"}) {
                for (var line : font.split(Component.translatable(key), listW - 12)) {
                    g.drawString(font, line, listX + 6, y, key.endsWith("keys") ? INK_SOFT : INK, false);
                    y += 11;
                }
                y += 6;
            }
            return;
        }
        // Its name, its mod, and a star to keep it at the top of the list.
        ListPage.Row r = row;
        boolean fav = com.repit.guidingwind.client.Favorites.has(r.target()), overStar = !book.menuOpen() && mouseX >= listX + listW - 14 && mouseX < listX + listW + 2 && mouseY >= listY - 3 && mouseY < listY + 13;
        String title = r.title().getString();
        g.drawString(font, fit(title, listW - 16), listX, listY + 1, INK, false);
        if (font.width(title) > listW - 16 && mouseX >= listX && mouseX < listX + listW - 16 && mouseY >= listY - 2 && mouseY < listY + 10) book.tooltip(List.of(r.title()));
        g.drawString(font, fit(r.subtitle(), listW), listX, listY + 12, INK_SOFT, false);
        star(g, listX + listW - 11, listY, fav ? 0xFF8A5A00 : overStar ? INK : INK_SOFT);
        if (fav) g.fill(listX + listW - 9, listY + 3, listX + listW - 4, listY + 6, 0xFFE0B020); // gold when kept
        Component starLabel = Component.translatable(fav ? "screen.guidingwind.favorites.remove" : "screen.guidingwind.favorites.add");
        if (overStar) book.tooltip(List.of(starLabel, Component.translatable("screen.guidingwind.favorites.hint").withStyle(net.minecraft.ChatFormatting.GRAY)));
        book.hits.add(new Hit(listX + listW - 14, listY - 3, listX + listW + 2, listY + 13, () -> page.favorite(r), starLabel.getString()));

        int top = listY + 23, bottom = foot - 4;
        g.fill(listX, top, listX + listW, bottom, 0x14603C1E);
        drawStructurePreview(g, top, members.size() > 1 ? bottom - 16 : bottom, mouseX, mouseY);
        if (members.size() > 1) { // which one of the group, and the two arrows
            int y = bottom - 16;
            g.fill(listX, y, listX + listW, y + 1, RULE);
            String count = (member + 1) + "/" + members.size();
            arrow(g, "\u2039", listX, y, "screen.guidingwind.group.previous", member - 1, mouseX, mouseY);
            arrow(g, "\u203A", listX + listW - 16, y, "screen.guidingwind.group.next", member + 1, mouseX, mouseY);
            String n = fit(nameOf(members.get(member)), listW - 40 - font.width(count)) + "  " + count;
            g.drawString(font, n, listX + (listW - font.width(n)) / 2, y + 5, INK, false);
        }
        outline(g, listX, top, listX + listW, bottom, 0xAA603C1E);

        // The way there: its price, with a cross when it is too much.
        int tier = page.lockedTier(r);
        boolean can = tier == 0 && canPay(r.cost());
        String label = tier > 0 ? Component.translatable("screen.guidingwind.tier.short", tier).getString()
                : Component.translatable("screen.guidingwind.preview.go").getString() + (r.cost() > 0 ? "  " + price(r.cost()).text() : "");
        int w = listW - 20;
        if (tier == 0 && r.cost() > 0 && font.width(label) > w - 4) // a long word in some languages: the price is never cut
            label = Component.translatable("screen.guidingwind.preview.go").getString() + "  " + (can ? "" : CROSS) + r.cost();
        book.button(g, listX, foot, w, fit(label, w - 4), can ? Style.WAX : Style.LOCKED, mouseX, mouseY, can ? this::go : null);
        if (!can && !book.menuOpen() && mouseX >= listX && mouseX < listX + w && mouseY >= foot && mouseY < foot + BTN_H)
            book.tooltip(List.of(Component.translatable(tier > 0 ? "screen.guidingwind.preview.tier" : "screen.guidingwind.preview.poor", tier > 0 ? tier : r.cost())));
    }

    private void arrow(GuiGraphics g, String sign, int x, int y, String key, int to, int mouseX, int mouseY) {
        boolean hover = !book.menuOpen() && mouseX >= x && mouseX < x + 16 && mouseY >= y && mouseY < y + 16;
        g.drawString(font, sign, x + 6, y + 5, hover ? INK_RED : INK, false);
        book.hits.add(new Hit(x, y, x + 16, y + 16, () -> turnTo(to, false), Component.translatable(key).getString()));
    }

    /** Off it goes: the wind, or the guide, leads there. */
    void go() {
        if (row == null || page.lockedTier(row) > 0 || !canPay(row.cost())) return;
        PacketDistributor.sendToServer(new SelectTargetPayload(row.target()));
        book.onClose();
    }

    @Override
    boolean dragged(double mx, double my, double dx, double dy) {
        previewTurn += dx * 0.02;
        previewPitch = Mth.clamp(previewPitch + dy * 0.01, -0.2, 1.4);
        return true;
    }

    @Override
    void scrolled(double mx, double my, double sy) {
        previewZoom = Mth.clamp(previewZoom * (sy > 0 ? 1.15 : 1 / 1.15), 0.5, 8);
    }

    /** Viewer's turn (added to the slow spin), tilt and zoom: drag to turn, scroll to zoom. */
    static double previewTurn, previewPitch = 0.55, previewZoom = 1;

    /** The structure's start piece as coloured ink dots turning slowly, or its silhouette when it was never visited. */
    private void drawStructurePreview(GuiGraphics g, int top, int bottom, int mouseX, int mouseY) {
        boolean biome = previewFor != null && previewFor.startsWith(com.repit.guidingwind.value.BiomePreview.PREFIX);
        int cx = listX + listW / 2, cy = (top + bottom) / 2;
        var v = previewVoxels;
        if (v == null || v.isEmpty()) {
            Component t = Component.translatable(v == null ? "screen.guidingwind.preview.loading" : biome ? "screen.guidingwind.preview.none_biome" : "screen.guidingwind.preview.none");
            var lines = font.split(t, listW - 8);
            for (int i = 0; i < lines.size(); i++) g.drawString(font, lines.get(i), listX + 4, cy - 10 + i * 10, INK_SOFT, false);
        } else {
            int minX = 255, minY = 255, minZ = 255, maxX = 0, maxY = 0, maxZ = 0;
            int k = !v.isEmpty() && v.get(0) < 0 && v.get(0) > -100 ? (int) -v.get(0) : 1; // cell size of a low-resolution model
            for (long p : v) { if (p < 0) continue; int x = (int) (p & 255), y = (int) (p >> 8 & 255), z = (int) (p >> 16 & 255); minX = Math.min(minX, x); maxX = Math.max(maxX, x); minY = Math.min(minY, y); maxY = Math.max(maxY, y); minZ = Math.min(minZ, z); maxZ = Math.max(maxZ, z); }
            double ox = (minX + maxX) / 2.0, oy = (minY + maxY) / 2.0, oz = (minZ + maxZ) / 2.0;
            double size = k * Math.max(1, Math.max(maxX - minX, Math.max(maxY - minY, maxZ - minZ)));
            long last = v.get(v.size() - 1);
            boolean fixed = last == com.repit.guidingwind.value.BiomePreview.FIXED_VIEW; // a cave: seen through its window, from the left, a little upward
            boolean side = last == com.repit.guidingwind.value.BiomePreview.SIDE_VIEW;   // a slice of sea: flat, from the side, filling the frame
            // A sea slice shows its whole width (no zooming out past that), its sandy floor resting on the frame's bottom.
            double scale = side ? (listW - 2 * PORTHOLE) / (double) (k * (maxX - minX + 1)) * 1.25 * Math.max(1, previewZoom) : Math.min(86, (bottom - top) * 0.82) / size * previewZoom; // a little closer than the whole window
            double yaw = side ? 0 : fixed ? 0.55 + previewTurn : (moves() ? System.currentTimeMillis() % 16000L : 2000) / 16000.0 * Math.PI * 2 + previewTurn,
                    pitch = side ? 0 : fixed ? previewPitch - 0.8 : previewPitch;
            g.enableScissor(listX, top, listX + listW, bottom);
            if (side) g.fillGradient(listX, top, listX + listW, bottom, previewLocked ? 0xFF2A2420 : 0xFF4A9AD8, previewLocked ? 0xFF15110F : 0xFF0B2A55); // the sea behind
            // Real blocks with their textures, built once into a mesh (cheap to draw every frame), the whole turning slowly.
            var pose = g.pose();
            pose.pushPose();
            pose.translate(cx, side ? bottom - PORTHOLE : cy, 150); // a sea slice rests on the porthole window's bottom
            pose.scale((float) scale, (float) -scale, (float) scale);
            pose.mulPose(com.mojang.math.Axis.XP.rotation((float) pitch));
            pose.mulPose(com.mojang.math.Axis.YP.rotation((float) yaw));
            pose.translate(-(ox + 0.5) * k, side ? -minY * k : -(oy + 0.5) * k, -(oz + 0.5) * k);
            pose.scale(k, k, k);
            g.flush(); // the page's text first: the silhouette colour must touch only the blocks
            boolean sketchy = last == com.repit.guidingwind.value.StructurePreview.SILHOUETTE; // only the volumes could be drawn
            if (previewLocked || sketchy) com.mojang.blaze3d.systems.RenderSystem.setShaderColor(0.08f, 0.06f, 0.05f, 1); // an ink silhouette
            PreviewMesh.draw(v, pose);
            // Liquids, blocks drawn by a block-entity renderer, and creatures: few, drawn each frame.
            com.mojang.blaze3d.platform.Lighting.setupFor3DItems();
            var dispatcher = minecraft.getBlockRenderer();
            var buffers = minecraft.renderBuffers().bufferSource();
            for (long p : v) {
                if (p < 0) continue;
                var state = net.minecraft.world.level.block.Block.stateById((int) (p >>> 24));
                boolean liquid = state.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock;
                if (!liquid && state.getRenderShape() != net.minecraft.world.level.block.RenderShape.ENTITYBLOCK_ANIMATED) continue;
                pose.pushPose();
                pose.translate(p & 255, p >> 8 & 255, p >> 16 & 255);
                if (liquid) waterTop(pose, buffers, state); // liquids have no block model
                else dispatcher.renderSingleBlock(state, pose, buffers, 0xF000F0, net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY);
                pose.popPose();
            }
            PreviewMesh.drawCreatures(v, pose, buffers, minX, maxX);
            buffers.endBatch();
            com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1, 1, 1, 1);
            pose.popPose();
            // Forget the preview's depth: what the page draws next (lock, reveal button) must stay in front of it.
            com.mojang.blaze3d.systems.RenderSystem.clear(org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT, net.minecraft.client.Minecraft.ON_OSX);
            g.disableScissor();
            if (side) drawPorthole(g, listX, top, listX + listW, bottom); // the sea is seen through a ship's porthole
            if (sketchy) { // a silhouette only: say so, in soft ink at the bottom of the view
                var lines = font.split(Component.translatable("screen.guidingwind.preview.silhouette"), listW - 8);
                for (int i = 0; i < lines.size(); i++) g.drawString(font, lines.get(i), listX + 4, bottom - 4 - (lines.size() - i) * 10, INK_SOFT, false);
            }
            if (previewLocked) {
                drawLock(g, cx, cy);
                String reveal = Component.translatable("screen.guidingwind.preview.reveal", previewCost).getString();
                int rw = font.width(reveal) + 28, rx = listX + (listW - rw) / 2, ry = bottom - BTN_H - 2 * GAP - (side ? PORTHOLE : 0);
                var pl = minecraft.player;
                boolean rich = pl != null && pl.getInventory().countItem(Items.EMERALD) >= previewCost;
                String sid = previewFor;
                g.pose().pushPose();
                g.pose().translate(0, 0, 300); // in front of the blocks
                book.button(g, rx, ry, rw, "", rich ? Style.WAX : Style.LOCKED, mouseX, mouseY,
                        rich ? () -> { previewVoxels = null; SEEN.remove(sid); PacketDistributor.sendToServer(new com.repit.guidingwind.network.RevealPreviewPayload(sid)); } : null);
                g.drawString(font, reveal, rx + 6, ry + 4, CREAM, false);
                g.renderItem(new ItemStack(Items.EMERALD), rx + rw - 19, ry);
                g.pose().popPose();
                book.hits.add(new Hit(rx, ry, rx + rw, ry + BTN_H, book.hits.removeLast().action(), Component.translatable("screen.guidingwind.preview.reveal.say", previewCost).getString()));
                if (!book.menuOpen() && mouseX >= rx && mouseX < rx + rw && mouseY >= ry && mouseY < ry + BTN_H) book.tooltip(List.of(Component.translatable("screen.guidingwind.preview.reveal.say", previewCost)));
            }
        }
    }

    /** The top of a water (or lava) block in a preview: its still texture, tinted and see-through, a little below the rim. */
    static void waterTop(com.mojang.blaze3d.vertex.PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buffers, net.minecraft.world.level.block.state.BlockState state) {
        boolean lava = state.getFluidState().is(net.minecraft.tags.FluidTags.LAVA);
        var sprite = net.minecraft.client.Minecraft.getInstance().getTextureAtlas(net.minecraft.world.inventory.InventoryMenu.BLOCK_ATLAS)
                .apply(net.minecraft.resources.ResourceLocation.withDefaultNamespace(lava ? "block/lava_still" : "block/water_still"));
        int color = lava ? 0xFFFFFFFF : 0xB03F76E4;
        var vc = buffers.getBuffer(net.minecraft.client.renderer.RenderType.translucent());
        var last = pose.last();
        float y = 0.875f;
        float[][] corners = {{0, 0}, {0, 1}, {1, 1}, {1, 0}};
        for (float[] c : corners)
            vc.addVertex(last.pose(), c[0], y, c[1]).setColor(color).setUv(sprite.getU(c[0]), sprite.getV(c[1]))
                    .setOverlay(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(last, 0, 1, 0);
    }

    /**
     * A square ship's porthole around the sea view, in pixel art: a riveted iron band (lit from the top left), a few rust
     * spots, rounded window corners, a dark rim and a faint glint on the glass. Drawn pixel by pixel in the GUI's own
     * pixels; about two thousand small quads, nothing to load.
     */
    /** Width of the porthole's iron band around a sea view, in GUI pixels. */
    static final int PORTHOLE = 7;

    static void drawPorthole(GuiGraphics g, int x0, int y0, int x1, int y1) {
        final int T = PORTHOLE, R = 6; // band width, window corner radius
        int ix0 = x0 + T, iy0 = y0 + T, ix1 = x1 - T, iy1 = y1 - T;
        var pose = g.pose();
        pose.pushPose();
        pose.translate(0, 0, 300);
        for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) {
            int w = window(x, y, ix0, iy0, ix1, iy1, R);
            if (w == 2) continue; // glass: the sea shows
            int col;
            int dOut = Math.min(Math.min(x - x0, x1 - 1 - x), Math.min(y - y0, y1 - 1 - y));
            if (dOut == 0) col = 0xFF1B1D22;                                     // outer outline
            else if (w == 1) col = 0xFF14161A;                                   // the window's dark rim
            else if (dOut == 1 && (x - x0 == 1 || y - y0 == 1)) col = 0xFFC4CAD3; // highlight, top and left
            else if (dOut == 1) col = 0xFF3A3E46;                                // shadow, bottom and right
            else {
                boolean lit = (x - x0) + (y - y0) < (x1 - x) + (y1 - y);
                col = lit ? 0xFF7F8691 : 0xFF5E646E;
                int h = (x * 73856093) ^ (y * 19349663);
                if ((h >>> 8 & 63) == 0) col = 0xFF8A5530;                        // rust
                else if ((h >>> 8 & 63) == 1) col = 0xFF6B3D22;
            }
            g.fill(x, y, x + 1, y + 1, col);
        }
        // Copper rivets in the middle of the band, evenly spaced, and one in each corner.
        int[][] rivet = {{0xFFF0B27A, 0xFFE09858, 0xFFB46A34}, {0xFFE09858, 0xFFB46A34, 0xFF7A4020}, {0xFFB46A34, 0xFF7A4020, 0xFF4E2812}};
        int m = T / 2;
        java.util.List<int[]> spots = new java.util.ArrayList<>();
        int nx = Math.max(2, (x1 - x0) / 26), ny = Math.max(2, (y1 - y0) / 26);
        for (int i = 0; i <= nx; i++) { int x = x0 + m + (x1 - x0 - 2 * m - 1) * i / nx; spots.add(new int[]{x, y0 + m}); spots.add(new int[]{x, y1 - 1 - m}); }
        for (int i = 1; i < ny; i++) { int y = y0 + m + (y1 - y0 - 2 * m - 1) * i / ny; spots.add(new int[]{x0 + m, y}); spots.add(new int[]{x1 - 1 - m, y}); }
        for (int[] s : spots) for (int r = 0; r < 3; r++) for (int c = 0; c < 3; c++) g.fill(s[0] - 1 + c, s[1] - 1 + r, s[0] + c, s[1] + r, rivet[r][c]);
        // A faint glint across the glass, top left.
        for (int i = 0; i < 10; i++) {
            g.fill(ix0 + 4 + i, iy0 + 13 - i, ix0 + 6 + i, iy0 + 14 - i, 0x30FFFFFF);
            g.fill(ix0 + 9 + i, iy0 + 13 - i, ix0 + 10 + i, iy0 + 14 - i, 0x20FFFFFF);
        }
        pose.popPose();
    }

    /** 2: inside the porthole's window; 1: the window's rim pixel; 0: the iron band. Rounded window corners. */
    static int window(int x, int y, int ix0, int iy0, int ix1, int iy1, int r) {
        if (x < ix0 - 1 || x > ix1 || y < iy0 - 1 || y > iy1) return 0;
        int dx = Math.max(Math.max(ix0 + r - x, x - (ix1 - 1 - r)), 0), dy = Math.max(Math.max(iy0 + r - y, y - (iy1 - 1 - r)), 0);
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
            "kkkkkkkkkkkkkk"};

    /** The padlock over a structure not visited yet, like a locked character in a fighting game. */
    void drawLock(GuiGraphics g, int cx, int cy) {
        int u = 1, x0 = cx - LOCK[0].length() * u / 2, y0 = cy - LOCK.length * u / 2;
        g.pose().pushPose();
        g.pose().translate(0, 0, 400); // above the blocks
        for (int r = 0; r < LOCK.length; r++) for (int c = 0; c < LOCK[r].length(); c++) {
            int col = switch (LOCK[r].charAt(c)) {
                case 'k' -> 0xFF2A2433; case 'w' -> 0xFFF0F0F2; case 'l' -> 0xFFB4B4BC; case 'm' -> 0xFF86868F;
                case 'd' -> 0xFF5A5A64; case 'g' -> 0xFFD9BC66; case 'G' -> 0xFF9A7A32; default -> 0;
            };
            if (col != 0) g.fill(x0 + c * u, y0 + r * u, x0 + (c + 1) * u, y0 + (r + 1) * u, col);
        }
        g.pose().popPose();
    }
}
