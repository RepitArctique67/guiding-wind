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
import org.jetbrains.annotations.Nullable;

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
            int ccx = centre.getX() >> 4, ccz = centre.getZ() >> 4;
            originX = (ccx - R) << 4;
            originZ = (ccz - R) << 4;
            Survey survey = new Survey(terrain);
            for (int cx = -R; cx <= R; cx++)
                for (int cz = -R; cz <= R; cz++)
                    survey.read(new ChunkPos(ccx + cx, ccz + cz), (cx + R) << 4, (cz + R) << 4);
            NativeImage img = survey.paint();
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

    /** What Surveyor knows of the ground, one pixel for each block. */
    private static final class Survey {
        /** The height of water: no relief is drawn on it. */
        private static final int FLAT = Integer.MIN_VALUE;

        private final Object terrain;
        private final Method get, palette;
        /** Found on the first chunk that has something to show. */
        private Method single, exists, depths, blocks, water;
        /** The colour of each pixel (-1: unexplored) and its height. */
        private final int[] rgb = new int[SIZE * SIZE], height = new int[SIZE * SIZE];

        Survey(Object terrain) throws ReflectiveOperationException {
            this.terrain = terrain;
            get = find(terrain.getClass(), "get", 1);
            palette = find(terrain.getClass(), "getBlockPalette", 1);
            Arrays.fill(rgb, -1);
        }

        /** Reads a chunk; its corner goes to (left, top) of the picture. */
        void read(ChunkPos pos, int left, int top) throws ReflectiveOperationException {
            Object chunk = get.invoke(terrain, pos);
            if (chunk == null) return;
            if (single == null)
                single = chunk.getClass().getMethod("toSingleLayer", Integer.class, Integer.class, int.class);
            Object layer = single.invoke(chunk, null, null, 999);
            if (layer == null) return;
            if (exists == null) {
                exists = layer.getClass().getMethod("exists");
                depths = layer.getClass().getMethod("depths");
                blocks = layer.getClass().getMethod("blocks");
                water = layer.getClass().getMethod("waterDepths");
            }
            BitSet found = (BitSet) exists.invoke(layer);
            int[] depth = (int[]) depths.invoke(layer),
                    block = (int[]) blocks.invoke(layer),
                    waterDepth = (int[]) water.invoke(layer);
            @SuppressWarnings("unchecked")
            IdMap<Block> names = (IdMap<Block>) palette.invoke(terrain, pos);
            for (int i = 0; i < 256; i++) {
                if (!found.get(i)) continue;
                int at = (top + (i & 15)) * SIZE + left + (i >> 4); // Surveyor: index = x * 16 + z
                boolean wet = waterDepth[i] > 0;
                // deeper water, darker
                rgb[at] = wet
                        ? shade(WATER, 1 - Math.min(0.45, waterDepth[i] * 0.04))
                        : color(names == null ? null : names.byId(block[i]));
                height[at] = wet ? FLAT : -depth[i];
            }
        }

        private static int color(@Nullable Block block) {
            return block == null ? 0x7F7F7F : block.defaultMapColor().col;
        }

        NativeImage paint() {
            NativeImage img = new NativeImage(SIZE, SIZE, true);
            for (int z = 0; z < SIZE; z++)
                for (int x = 0; x < SIZE; x++) {
                    int at = z * SIZE + x;
                    if (rgb[at] < 0) { // unexplored: the bare page
                        img.setPixelRGBA(x, z, 0);
                        continue;
                    }
                    int col = mix(shade(rgb[at], relief(at)), PARCHMENT, 0.3); // printed on the page
                    // ABGR
                    img.setPixelRGBA(x, z, 0xFF000000 | (col & 0xFF) << 16 | (col & 0xFF00) | (col >> 16 & 0xFF));
                }
            return img;
        }

        /** Lit from the north: lighter where the ground rises toward the south, darker where it falls. */
        private double relief(int at) {
            int north = at - SIZE;
            if (north < 0 || rgb[north] < 0 || height[at] == FLAT || height[north] == FLAT) return 1;
            return height[at] > height[north] ? 1.12 : height[at] < height[north] ? 0.82 : 1;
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

    private static void findTiles() throws ReflectiveOperationException {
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

    /** World point (x, z) is at (cx, cy) of the screen; zoom: pixels for one block. */
    private record View(double x, double z, double zoom, int cx, int cy) {
        int screenX(double worldX) {
            return (int) Math.floor(cx + (worldX - x) * zoom);
        }

        int screenY(double worldZ) {
            return (int) Math.floor(cy + (worldZ - z) * zoom);
        }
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
            if (dataClass == null) findTiles();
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
            View view = new View(viewX, viewZ, zoom, cx, cy);
            RenderSystem.enableBlend();
            graphics.setColor(1, 1, 1, 0.55f); // lighter ink, like the parchment of AA4's own book
            try {
                for (Object quartet : (Iterable<?>) it)
                    for (Object tile : (Iterable<?>) quartet) drawTile(graphics, tile, minCX << 4, minCZ << 4, view);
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

    /** A tile is half a chunk; it counts from the corner (left, top) of the map, in blocks. */
    private static void drawTile(GuiGraphics graphics, Object tile, int left, int top, View view)
            throws ReflectiveOperationException {
        Object texture = subTexture.get(tile);
        if (texture == null) return;
        ResourceLocation id = (ResourceLocation) texId.invoke(texture);
        if (id == null) return;
        double x = left + subX.getInt(tile) * 8.0, z = top + subY.getInt(tile) * 8.0;
        int x0 = view.screenX(x), y0 = view.screenY(z), x1 = view.screenX(x + 8), y1 = view.screenY(z + 8);
        if (x1 <= x0 || y1 <= y0) return;
        int u = (int) texU.invoke(tile) * 8, v = (int) texV.invoke(tile) * 8;
        graphics.blit(id, x0, y0, x1 - x0, y1 - y0, u, v, 8, 8, 32, 48);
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
