package com.repit.guidingwind.compat.fieldguide;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.repit.guidingwind.GuidingWind;
import java.io.Reader;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.fml.ModList;

/**
 * Field Guide (modid {@code fieldguide}): the mobs a player has scanned with the spyglass.
 * No compile dependency: the live set is read by reflection
 * ({@code FieldGuideProgressManager.getInstance().getProgress(uuid).getUnlockedEntries()}); if that
 * API moved, its save file {@code <world>/fieldguide_progress/<uuid>.json} ("unlocked") is read
 * instead. Entries are typed canonical ids ("entity:minecraft/fox"), sometimes with "#variant"; anything that is not a living mob
 * (plants, blocks, structures of the guide) is dropped, so any mob of any mod works.
 */
public final class FieldGuideCompat {

    public static final String MODID = "fieldguide";
    private static final String MANAGER = "com.evandev.fieldguide.server.progress.FieldGuideProgressManager";

    private static Method getInstance, getProgress, getUnlocked;
    private static boolean reflectionFailed, warned;

    public static boolean loaded() {
        return ModList.get().isLoaded(MODID);
    }

    /** Mobs this player discovered, sorted by id. Empty if Field Guide is absent or unreadable. */
    public static List<EntityType<?>> discovered(ServerPlayer player) {
        if (!loaded()) return List.of();
        Collection<String> raw = live(player);
        if (raw == null) raw = saved(player);
        return mobs(raw);
    }

    /** Keeps the entries that are living mobs (variant suffix removed), sorted by id, no duplicates. */
    public static List<EntityType<?>> mobs(Collection<String> entries) {
        TreeMap<String, EntityType<?>> out = new TreeMap<>();
        for (String entry : entries) {
            if (entry == null) continue;
            int hash = entry.indexOf('#');
            String subject = hash >= 0 ? entry.substring(0, hash) : entry;
            // Field Guide 1.27 stores canonical ids typed by kind: "entity:minecraft/fox" (= minecraft:fox);
            // "block:..." / "item:..." entries are not mobs. Plain "minecraft:fox" is accepted too.
            if (subject.startsWith("entity:")) {
                String rest = subject.substring("entity:".length());
                int slash = rest.indexOf('/');
                if (slash <= 0) continue;
                subject = rest.substring(0, slash) + ":" + rest.substring(slash + 1);
            } else if (subject.indexOf(':') > 0
                    && subject.substring(0, subject.indexOf(':')).matches("block|item|plant|structure|biome")) {
                continue;
            }
            ResourceLocation id = ResourceLocation.tryParse(subject);
            if (id == null) continue;
            BuiltInRegistries.ENTITY_TYPE
                    .getOptional(id)
                    .filter(t -> t.getCategory() != MobCategory.MISC)
                    .ifPresent(t -> out.put(id.toString(), t));
        }
        return List.copyOf(out.values());
    }

    @SuppressWarnings("unchecked")
    private static Collection<String> live(ServerPlayer player) {
        if (reflectionFailed) return null;
        try {
            if (getInstance == null) {
                Class<?> mgr = Class.forName(MANAGER);
                getInstance = mgr.getMethod("getInstance");
                getProgress = mgr.getMethod("getProgress", UUID.class);
                getUnlocked = getProgress.getReturnType().getMethod("getUnlockedEntries");
            }
            Object progress = getProgress.invoke(getInstance.invoke(null), player.getUUID());
            if (progress == null) return null;
            Object set = getUnlocked.invoke(progress);
            return set instanceof Collection<?> c ? new ArrayList<>((Collection<String>) c) : null;
        } catch (ReflectiveOperationException | LinkageError | ClassCastException e) {
            reflectionFailed = true;
            GuidingWind.LOGGER.info("Field Guide API not found ({}), reading its save files instead", e.toString());
            return null;
        }
    }

    private static Collection<String> saved(ServerPlayer player) {
        Path file = player.server
                .getWorldPath(LevelResource.ROOT)
                .resolve("fieldguide_progress")
                .resolve(player.getUUID() + ".json");
        if (!Files.isRegularFile(file)) return List.of();
        try (Reader r = Files.newBufferedReader(file)) {
            JsonElement json = JsonParser.parseReader(r);
            List<String> out = new ArrayList<>();
            if (json instanceof JsonObject o
                    && o.has("unlocked")
                    && o.get("unlocked").isJsonArray()) {
                for (JsonElement el : o.getAsJsonArray("unlocked")) if (el.isJsonPrimitive()) out.add(el.getAsString());
            }
            return out;
        } catch (Exception e) {
            if (!warned) {
                warned = true;
                GuidingWind.LOGGER.warn("Could not read Field Guide progress {}", file, e);
            }
            return List.of();
        }
    }

    private FieldGuideCompat() {}
}
