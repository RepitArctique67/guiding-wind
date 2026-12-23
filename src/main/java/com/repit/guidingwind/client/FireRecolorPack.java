package com.repit.guidingwind.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import com.repit.guidingwind.GuidingWind;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.SharedConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.AbstractPackResources;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackSelectionConfig;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.resources.IoSupplier;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.AddPackFindersEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

/**
 * When Windy is installed, its own "wind" sprites are read from Windy's jar at startup and
 * recoloured to a fire gradient IN MEMORY, then served by this hidden, always-on resource pack as
 * guidingwind:particle/windy_fire/wind_N. Nothing of Windy is copied into our jar or written to
 * disk: Windy's textures stay Windy's (LGPL), the player already has them. If anything fails
 * (Windy changed its files), {@link #ready()} stays false and the Nether uses our own fire art.
 */
public final class FireRecolorPack extends AbstractPackResources {
    private static final Logger LOG = LogUtils.getLogger();
    private static final int FRAMES = 31; // keep in sync with Style.WINDY_FIRE and windy_streak_fire.json
    private static final String PREFIX = "textures/particle/windy_fire/";
    /** Fire gradient, p = 0 (tail) to 1 (head). Same stops as tools/WindTextures. */
    private static final double[] STOPS = {0, 0.18, 0.40, 0.62, 0.82, 0.94, 1};

    private static final int[] COLORS = {0x3A0C08, 0x8A1A0C, 0xD8381A, 0xFF7A1A, 0xFFC23A, 0xFFEE88, 0xFFFBE6};

    /** Path under the pack (textures/particle/windy_fire/wind_N.png) -> recoloured PNG bytes. */
    private static final Map<String, byte[]> PNGS = new LinkedHashMap<>();

    private static boolean ready;

    public static boolean ready() {
        return ready;
    }

    static void addPack(AddPackFindersEvent event) {
        if (event.getPackType() != PackType.CLIENT_RESOURCES || !build()) return;
        PackLocationInfo info = new PackLocationInfo(
                GuidingWind.MODID + "_windy_fire",
                Component.literal("Guiding Wind: Windy ablaze"),
                PackSource.BUILT_IN,
                Optional.empty());
        Pack.ResourcesSupplier supplier = new Pack.ResourcesSupplier() {
            @Override
            public PackResources openPrimary(PackLocationInfo location) {
                return new FireRecolorPack(location);
            }

            @Override
            public PackResources openFull(PackLocationInfo location, Pack.Metadata metadata) {
                return new FireRecolorPack(location);
            }
        };
        Pack pack = Pack.readMetaAndCreate(
                info, supplier, PackType.CLIENT_RESOURCES, new PackSelectionConfig(true, Pack.Position.TOP, false));
        if (pack == null) {
            ready = false;
            return;
        }
        event.addRepositorySource(consumer -> consumer.accept(pack));
    }

    /** Reads and recolours Windy's frames once. True if every frame is there. */
    private static boolean build() {
        if (ready) return true;
        try {
            var file = ModList.get().getModFileById("windy");
            if (file == null) return false;
            for (int i = 0; i < FRAMES; i++) {
                Path src = file.getFile()
                        .findResource("assets", "windy", "textures", "particle", "wind", "wind_" + i + ".png");
                if (!Files.exists(src)) {
                    LOG.warn("Guiding Wind: Windy sprite wind_{} not found, the Nether uses our own fire streaks", i);
                    PNGS.clear();
                    return false;
                }
                try (InputStream in = Files.newInputStream(src);
                        NativeImage img = NativeImage.read(NativeImage.Format.RGBA, in)) {
                    recolour(img);
                    PNGS.put(PREFIX + "wind_" + i + ".png", img.asByteArray());
                }
            }
            ready = true;
        } catch (Exception ex) {
            LOG.warn("Guiding Wind: could not recolour Windy's sprites, the Nether uses our own fire streaks", ex);
            PNGS.clear();
        }
        return ready;
    }

    /** Fire gradient along x (the streak flows left = tail to right = head); keeps Windy's shading and alpha. */
    private static void recolour(NativeImage img) {
        int w = img.getWidth(), h = img.getHeight(), x0 = w, x1 = -1;
        for (int x = 0; x < w; x++) {
            for (int y = 0; y < h; y++) {
                if ((img.getPixelRGBA(x, y) >>> 24) != 0) {
                    x0 = Math.min(x0, x);
                    x1 = x;
                    break;
                }
            }
        }
        if (x1 < 0) return; // empty frame
        double span = Math.max(1, x1 - x0);
        for (int x = x0; x <= x1; x++) {
            double progress = (x - x0) / span;
            int fire = fire(progress);
            for (int y = 0; y < h; y++) {
                int color = img.getPixelRGBA(x, y); // ABGR
                int a = color >>> 24;
                if (a == 0) continue;
                double lum = Math.max(color & 0xFF, Math.max((color >> 8) & 0xFF, (color >> 16) & 0xFF)) / 255.0;
                int r = (int) (((fire >> 16) & 0xFF) * lum),
                        g = (int) (((fire >> 8) & 0xFF) * lum),
                        b = (int) ((fire & 0xFF) * lum);
                a = (int) (a * (0.55 + 0.45 * Math.min(1, progress * 1.5))); // the ember tail is fainter
                img.setPixelRGBA(x, y, (a << 24) | (b << 16) | (g << 8) | r);
            }
        }
    }

    private static int fire(double progress) {
        progress = Math.max(0, Math.min(1, progress));
        int i = 1;
        while (i < STOPS.length - 1 && progress > STOPS[i]) i++;
        double t = (progress - STOPS[i - 1]) / (STOPS[i] - STOPS[i - 1]);
        int a = COLORS[i - 1], b = COLORS[i], rgb = 0;
        for (int sh = 0; sh <= 16; sh += 8) {
            int ca = (a >> sh) & 0xFF, cb = (b >> sh) & 0xFF;
            rgb |= ((int) Math.round(ca + (cb - ca) * t)) << sh;
        }
        return rgb;
    }

    private FireRecolorPack(PackLocationInfo location) {
        super(location);
    }

    @Override
    public @Nullable IoSupplier<InputStream> getRootResource(String... elements) {
        if (elements.length == 1 && "pack.mcmeta".equals(elements[0])) {
            int format = SharedConstants.getCurrentVersion().getPackVersion(PackType.CLIENT_RESOURCES);
            byte[] json = ("{\"pack\":{\"description\":\"Guiding Wind: Windy ablaze\",\"pack_format\":" + format + "}}")
                    .getBytes(StandardCharsets.UTF_8);
            return () -> new ByteArrayInputStream(json);
        }
        return null;
    }

    @Override
    public @Nullable IoSupplier<InputStream> getResource(PackType type, ResourceLocation location) {
        if (type != PackType.CLIENT_RESOURCES || !GuidingWind.MODID.equals(location.getNamespace())) return null;
        byte[] png = PNGS.get(location.getPath());
        return png == null ? null : () -> new ByteArrayInputStream(png);
    }

    @Override
    public void listResources(PackType type, String namespace, String path, ResourceOutput output) {
        if (type != PackType.CLIENT_RESOURCES || !GuidingWind.MODID.equals(namespace)) return;
        String dir = path.endsWith("/") ? path : path + "/";
        for (Map.Entry<String, byte[]> e : PNGS.entrySet()) {
            if (e.getKey().startsWith(dir)) {
                byte[] png = e.getValue();
                output.accept(
                        ResourceLocation.fromNamespaceAndPath(namespace, e.getKey()),
                        () -> new ByteArrayInputStream(png));
            }
        }
    }

    @Override
    public Set<String> getNamespaces(PackType type) {
        return type == PackType.CLIENT_RESOURCES ? Set.of(GuidingWind.MODID) : Set.of();
    }

    @Override
    public boolean isHidden() {
        return true;
    }

    @Override
    public void close() {}
}
