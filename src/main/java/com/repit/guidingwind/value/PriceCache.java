package com.repit.guidingwind.value;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;

/**
 * Last auto-pricing result, saved with the world ({@code data/guidingwind_prices.dat}) so the next
 * start has its prices at once. Valid only while its fingerprint matches: world seed, every mod and
 * its version, the selected datapacks, the dimensions, and {@link #FORMAT}. Anything else changes
 * → full recomputation. A {@code /reload} always recomputes (datapack files may have been edited).
 */
public final class PriceCache extends SavedData {
    /** Bump whenever the pricing algorithm changes. */
    static final int FORMAT = 1;

    static final String NAME = "guidingwind_prices";

    String fingerprint = "";
    String calibration = "";
    Map<ResourceLocation, AutoPricing.StructureInfo> structures = Map.of();
    Map<ResourceKey<Level>, Map<ResourceLocation, Integer>> biomePrices = Map.of();
    Map<ResourceKey<Level>, Set<ResourceLocation>> sampled = Map.of();

    static SavedData.Factory<PriceCache> factory() {
        return new SavedData.Factory<>(PriceCache::new, PriceCache::load);
    }

    static @Nullable PriceCache read(MinecraftServer server) {
        return server.overworld().getDataStorage().get(factory(), NAME);
    }

    static void write(
            MinecraftServer server,
            String fingerprint,
            String calibration,
            Map<ResourceLocation, AutoPricing.StructureInfo> structures,
            Map<ResourceKey<Level>, Map<ResourceLocation, Integer>> biomePrices,
            Map<ResourceKey<Level>, Set<ResourceLocation>> sampled) {
        PriceCache c = server.overworld().getDataStorage().computeIfAbsent(factory(), NAME);
        c.fingerprint = fingerprint;
        c.calibration = calibration;
        c.structures = structures;
        c.biomePrices = biomePrices;
        c.sampled = sampled;
        c.setDirty();
    }

    /** Hash of everything the prices depend on. Server thread. */
    static String fingerprint(MinecraftServer server) {
        StringBuilder sb = new StringBuilder("format=")
                .append(FORMAT)
                .append("|seed=")
                .append(server.getWorldData().worldGenOptions().seed());
        List<String> parts = new ArrayList<>();
        ModList.get().getMods().forEach(m -> parts.add("mod:" + m.getModId() + "@" + m.getVersion()));
        server.getPackRepository().getSelectedIds().forEach(id -> parts.add("pack:" + id));
        for (ServerLevel level : server.getAllLevels())
            parts.add("dim:" + level.dimension().location());
        Collections.sort(parts);
        parts.forEach(p -> sb.append('|').append(p));
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(sb.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(d);
        } catch (Exception e) {
            return sb.toString(); // SHA-256 is always present; plain text still works as a key
        }
    }

    /**
     * Dev check (GameTest): the saved copy matches the live prices after an NBT round trip, and the
     * fingerprint is stable. Returns null when everything matches, else what differs.
     */
    public static @Nullable String selfTest(MinecraftServer server) {
        PriceCache stored = read(server);
        if (stored == null) return "prices not saved yet";
        if (!fingerprint(server).equals(fingerprint(server))) return "unstable fingerprint";
        if (!fingerprint(server).equals(stored.fingerprint)) return "fingerprint mismatch";
        PriceCache back = load(stored.save(new CompoundTag(), server.registryAccess()), server.registryAccess());
        if (!back.fingerprint.equals(stored.fingerprint) || !back.calibration.equals(AutoPricing.calibration))
            return "header differs";
        if (!back.biomePrices.equals(AutoPricing.biomePricesView()) || !back.sampled.equals(AutoPricing.sampledView()))
            return "biomes differ";
        var live = AutoPricing.structures();
        if (live.size() != back.structures.size()) return "structure count differs";
        for (var entry : live.entrySet()) {
            var a = entry.getValue();
            var b = back.structures.get(entry.getKey());
            if (b == null
                    || a.price() != b.price()
                    || a.lootValue() != b.lootValue()
                    || a.meanDistance() != b.meanDistance()
                    || !a.tables().equals(b.tables())
                    || !Objects.toString(a.source(), "").equals(b.source()))
                return "structure differs: " + entry.getKey();
        }
        return null;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putString("fingerprint", fingerprint);
        tag.putString("calibration", calibration);
        ListTag list = new ListTag();
        structures.forEach((id, info) -> {
            CompoundTag saved = new CompoundTag();
            saved.putString("id", id.toString());
            saved.putDouble("loot", info.lootValue());
            saved.putDouble("distance", info.meanDistance());
            ListTag tables = new ListTag();
            info.tables().forEach(rl -> tables.add(StringTag.valueOf(rl.toString())));
            saved.put("tables", tables);
            saved.putString("source", info.source() == null ? "" : info.source());
            saved.putInt("price", info.price());
            list.add(saved);
        });
        tag.put("structures", list);
        CompoundTag biomes = new CompoundTag();
        biomePrices.forEach((dim, m) -> {
            CompoundTag d = new CompoundTag();
            m.forEach((b, p) -> d.putInt(b.toString(), p));
            biomes.put(dim.location().toString(), d);
        });
        tag.put("biomes", biomes);
        CompoundTag seen = new CompoundTag();
        sampled.forEach((dim, set) -> {
            ListTag l = new ListTag();
            set.forEach(rl -> l.add(StringTag.valueOf(rl.toString())));
            seen.put(dim.location().toString(), l);
        });
        tag.put("sampled", seen);
        return tag;
    }

    private static PriceCache load(CompoundTag tag, HolderLookup.Provider registries) {
        PriceCache cache = new PriceCache();
        try {
            cache.fingerprint = tag.getString("fingerprint");
            cache.calibration = tag.getString("calibration");
            Map<ResourceLocation, AutoPricing.StructureInfo> st = new HashMap<>();
            for (Tag e : tag.getList("structures", Tag.TAG_COMPOUND)) {
                CompoundTag saved = (CompoundTag) e;
                List<ResourceLocation> tables = new ArrayList<>();
                for (Tag s : saved.getList("tables", Tag.TAG_STRING))
                    tables.add(ResourceLocation.parse(s.getAsString()));
                st.put(
                        ResourceLocation.parse(saved.getString("id")),
                        new AutoPricing.StructureInfo(
                                saved.getDouble("loot"),
                                saved.getDouble("distance"),
                                tables,
                                saved.getString("source"),
                                saved.getInt("price")));
            }
            Map<ResourceKey<Level>, Map<ResourceLocation, Integer>> bp = new HashMap<>();
            CompoundTag biomes = tag.getCompound("biomes");
            for (String dim : biomes.getAllKeys()) {
                CompoundTag data = biomes.getCompound(dim);
                Map<ResourceLocation, Integer> m = new HashMap<>();
                for (String b : data.getAllKeys()) m.put(ResourceLocation.parse(b), data.getInt(b));
                bp.put(ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(dim)), m);
            }
            Map<ResourceKey<Level>, Set<ResourceLocation>> sm = new HashMap<>();
            CompoundTag seen = tag.getCompound("sampled");
            for (String dim : seen.getAllKeys()) {
                Set<ResourceLocation> s = new HashSet<>();
                for (Tag b : seen.getList(dim, Tag.TAG_STRING)) s.add(ResourceLocation.parse(b.getAsString()));
                sm.put(ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(dim)), s);
            }
            cache.structures = st;
            cache.biomePrices = bp;
            cache.sampled = sm;
        } catch (RuntimeException e) { // corrupted or hand-edited file: ignore it, prices get recomputed
            cache.fingerprint = "";
        }
        return cache;
    }
}
