package com.repit.guidingwind.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.repit.guidingwind.GuidingWind;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.BitSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.IdMap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.neoforged.fml.ModList;

/**
 * The Antique Atlas map inside the book: the terrain Surveyor already knows on the client (the chunks the
 * player explored, the same data AA4 draws), painted once into a texture in the book's inks. No compile
 * dependency: reflection on folk.sisby.surveyor.* (a Fabric mod run through Connector); any failure hides the
 * map and the Atlas page falls back to its list of landmarks.
 */
public final class AtlasMap {
    /** Chunks painted around the centre: a 25 x 25 chunk square (400 blocks). */
    public static final int R = 12, SIZE = (2 * R + 1) * 16;

    public static final ResourceLocation TEXTURE = GuidingWind.id("atlas_map");
    private static final int PARCHMENT = 0xE6D5AE, WATER = 0x3F76E4;
    public static int originX, originZ;
    private static DynamicTexture texture;
    private static boolean broken;

    public static boolean available() {
        return !broken && ModList.get().isLoaded("surveyor");
    }

    /** Paints the explored terrain around {@code centre}; false if Surveyor has no terrain here (or changed). */
    public static boolean build(Level level, BlockPos centre) {
        try {
            Object summary = find(Class.forName("folk.sisby.surveyor.WorldSummary"), "of", 1)
                    .invoke(null, level);
            Object terrain = summary == null
                    ? null
                    : find(summary.getClass(), "terrain", 0).invoke(summary);
            if (terrain == null) return false;
            Method get = find(terrain.getClass(), "get", 1), palette = find(terrain.getClass(), "getBlockPalette", 1);
            Method single = null, exists = null, depths = null, blocks = null, water = null;
            int ccx = centre.getX() >> 4, ccz = centre.getZ() >> 4;
            originX = (ccx - R) << 4;
            originZ = (ccz - R) << 4;
            int[] rgb = new int[SIZE * SIZE], height = new int[SIZE * SIZE];
            Arrays.fill(rgb, -1);
            for (int cx = ccx - R; cx <= ccx + R; cx++)
                for (int cz = ccz - R; cz <= ccz + R; cz++) {
                    ChunkPos cp = new ChunkPos(cx, cz);
                    Object chunk = get.invoke(terrain, cp);
                    if (chunk == null) continue;
                    if (single == null)
                        single = chunk.getClass().getMethod("toSingleLayer", Integer.class, Integer.class, int.class);
                    Object raw = single.invoke(chunk, null, null, 999);
                    if (raw == null) continue;
                    if (exists == null) {
                        exists = raw.getClass().getMethod("exists");
                        depths = raw.getClass().getMethod("depths");
                        blocks = raw.getClass().getMethod("blocks");
                        water = raw.getClass().getMethod("waterDepths");
                    }
                    BitSet found = (BitSet) exists.invoke(raw);
                    int[] d = (int[]) depths.invoke(raw),
                            b = (int[]) blocks.invoke(raw),
                            pixels = (int[]) water.invoke(raw);
                    @SuppressWarnings("unchecked")
                    IdMap<Block> pal = (IdMap<Block>) palette.invoke(terrain, cp);
                    for (int i = 0; i < 256; i++) {
                        if (!found.get(i)) continue;
                        // Surveyor: index = x * 16 + z
                        int px = ((cx - ccx + R) << 4) + (i >> 4), pz = ((cz - ccz + R) << 4) + (i & 15);
                        int at = pz * SIZE + px;
                        Block block = pal == null ? null : pal.byId(b[i]);
                        int col = block == null ? 0x7F7F7F : block.defaultMapColor().col;
                        // deeper water, darker
                        if (pixels[i] > 0) col = shade(WATER, 1 - Math.min(0.45, pixels[i] * 0.04));
                        rgb[at] = col;
                        height[at] = pixels[i] > 0 ? Integer.MIN_VALUE : -d[i];
                    }
                }
            NativeImage img = new NativeImage(SIZE, SIZE, true);
            for (int z = 0; z < SIZE; z++)
                for (int x = 0; x < SIZE; x++) {
                    int at = z * SIZE + x, col = rgb[at];
                    if (col < 0) { // unexplored: the bare page
                        img.setPixelRGBA(x, z, 0);
                        continue;
                    }
                    if (z > 0
                            && height[at] != Integer.MIN_VALUE
                            && height[at - SIZE] != Integer.MIN_VALUE
                            && rgb[at - SIZE] >= 0) // relief, lit from the north
                    col = shade(col, height[at] > height[at - SIZE] ? 1.12 : height[at] < height[at - SIZE] ? 0.82 : 1);
                    col = mix(col, PARCHMENT, 0.3); // printed on the page
                    // ABGR
                    img.setPixelRGBA(x, z, 0xFF000000 | (col & 0xFF) << 16 | (col & 0xFF00) | (col >> 16 & 0xFF));
                }
            if (texture == null) {
                texture = new DynamicTexture(img);
                Minecraft.getInstance().getTextureManager().register(TEXTURE, texture);
            } else {
                texture.setPixels(img);
            }
            texture.upload();
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            broken = true;
            GuidingWind.LOGGER.warn("Guiding Wind: Surveyor map unavailable in the book ({})", e.toString());
            return false;
        }
    }

    // ------------------------------------------------------------------ Antique Atlas's own drawing

    private static boolean tilesBroken;
    private static Class<?> dataClass, iterClass, rectClass, subClass;
    private static Method getOrCreate, setScope, setStep, texU, texV, texId;
    private static Field subTexture, subX, subY;

    public static boolean tilesAvailable() {
        return !tilesBroken && ModList.get().isLoaded("antique_atlas");
    }

    /**
     * Draws the map with Antique Atlas's own hand-drawn tiles (the same autotiling as its book): its tile iterator gives,
     * for every half chunk, the biome's sepia picture and which corner of it fits the neighbours. Screen point (cx, cy)
     * shows world point (viewX, viewZ); zoom = pixels per block. False if AA4 is missing or changed.
     */
    public static boolean drawTiles(
            GuiGraphics graphics, Level level, double viewX, double viewZ, double zoom, int cx, int cy, int w, int h) {
        if (!tilesAvailable()) return false;
        try {
            if (dataClass == null) {
                dataClass = Class.forName("folk.sisby.antique_atlas.WorldAtlasData");
                iterClass = Class.forName("folk.sisby.antique_atlas.gui.tiles.TileRenderIterator");
                rectClass = Class.forName("folk.sisby.antique_atlas.util.Rect");
                subClass = Class.forName("folk.sisby.antique_atlas.gui.tiles.SubTile");
                getOrCreate = find(dataClass, "getOrCreate", 1);
                setScope = iterClass.getMethod("setScope", rectClass);
                setStep = iterClass.getMethod("setStep", int.class);
                texU = subClass.getMethod("getTextureU");
                texV = subClass.getMethod("getTextureV");
                subTexture = subClass.getField("texture");
                subX = subClass.getField("x");
                subY = subClass.getField("y");
                texId = Class.forName("folk.sisby.antique_atlas.TileTexture").getMethod("id");
            }
            Object data = getOrCreate.invoke(null, level.dimension());
            if (data == null) return false;
            int minCX = (int) Math.floor((viewX - w / 2.0 / zoom) / 16) - 1,
                    maxCX = (int) Math.floor((viewX + w / 2.0 / zoom) / 16) + 1;
            int minCZ = (int) Math.floor((viewZ - h / 2.0 / zoom) / 16) - 1,
                    maxCZ = (int) Math.floor((viewZ + h / 2.0 / zoom) / 16) + 1;
            Object it = iterClass.getConstructor(dataClass).newInstance(data);
            setScope.invoke(
                    it,
                    rectClass
                            .getConstructor(int.class, int.class, int.class, int.class)
                            .newInstance(minCX, minCZ, maxCX, maxCZ));
            setStep.invoke(it, 1);
            double size = 8 * zoom; // a sub-tile is half a chunk
            RenderSystem.enableBlend();
            graphics.setColor(1, 1, 1, 0.55f); // lighter ink, like the parchment of AA4's own book
            try {
                for (Object quartet : (Iterable<?>) it)
                    for (Object sub : (Iterable<?>) quartet) {
                        Object tex = subTexture.get(sub);
                        if (tex == null) continue;
                        ResourceLocation id = (ResourceLocation) texId.invoke(tex);
                        if (id == null) continue;
                        double wx = (minCX << 4) + subX.getInt(sub) * 8.0, wz = (minCZ << 4) + subY.getInt(sub) * 8.0;
                        int x0 = (int) Math.floor(cx + (wx - viewX) * zoom),
                                y0 = (int) Math.floor(cy + (wz - viewZ) * zoom);
                        int x1 = (int) Math.floor(cx + (wx + 8 - viewX) * zoom),
                                y1 = (int) Math.floor(cy + (wz + 8 - viewZ) * zoom);
                        if (x1 <= x0 || y1 <= y0) continue;
                        graphics.blit(
                                id,
                                x0,
                                y0,
                                x1 - x0,
                                y1 - y0,
                                (int) texU.invoke(sub) * 8,
                                (int) texV.invoke(sub) * 8,
                                8,
                                8,
                                32,
                                48);
                    }
            } finally {
                graphics.setColor(1, 1, 1, 1);
            }
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            tilesBroken = true;
            GuidingWind.LOGGER.warn("Guiding Wind: Antique Atlas tiles unavailable in the book ({})", e.toString());
            return false;
        }
    }

    /** Opens Antique Atlas's own screen (its full book), if installed. */
    public static void openAtlas() {
        try {
            var mc = Minecraft.getInstance();
            mc.setScreen(null); // AA4 opens only when no other screen is open
            Object s = find(Class.forName("folk.sisby.antique_atlas.AntiqueAtlas"), "openAtlasScreen", 0)
                    .invoke(null);
            if (s instanceof Screen screen && mc.screen != screen) mc.setScreen(screen);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            GuidingWind.LOGGER.warn("Guiding Wind: could not open Antique Atlas ({})", e.toString());
        }
    }

    private static int shade(int c, double k) {
        int r = (int) Math.min(255, (c >> 16 & 255) * k),
                g = (int) Math.min(255, (c >> 8 & 255) * k),
                b = (int) Math.min(255, (c & 255) * k);
        return r << 16 | g << 8 | b;
    }

    private static int mix(int a, int b, double t) {
        int r = (int) ((a >> 16 & 255) * (1 - t) + (b >> 16 & 255) * t),
                g = (int) ((a >> 8 & 255) * (1 - t) + (b >> 8 & 255) * t),
                bl = (int) ((a & 255) * (1 - t) + (b & 255) * t);
        return r << 16 | g << 8 | bl;
    }

    private static Method find(Class<?> c, String name, int arity) throws NoSuchMethodException {
        for (Method m : c.getMethods()) if (m.getName().equals(name) && m.getParameterCount() == arity) return m;
        throw new NoSuchMethodException(c.getName() + "." + name);
    }

    private AtlasMap() {}
}
