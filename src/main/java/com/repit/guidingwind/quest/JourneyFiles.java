package com.repit.guidingwind.quest;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.repit.guidingwind.GuidingWind;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;

/**
 * Journeys written in files, read again by /reload: {@code data/<namespace>/guidingwind/quests/*.json} in a datapack, or
 * {@code config/guidingwind/quests/*.json} (their id is then {@code config:<name>}). A file may name the quests it is for;
 * any file can also be used by its id from a quest, a reward or a command.
 */
public final class JourneyFiles extends SimpleJsonResourceReloadListener {
    private static volatile Map<ResourceLocation, JsonObject> files = Map.of();
    private static volatile Map<ResourceLocation, List<JsonObject>> byQuest = Map.of();

    public JourneyFiles() {
        super(new Gson(), "guidingwind/quests");
    }

    @Override
    protected void apply(Map<ResourceLocation, JsonElement> found, ResourceManager manager, ProfilerFiller profiler) {
        Map<ResourceLocation, JsonObject> all = new TreeMap<>();
        found.forEach((id, e) -> {
            if (e instanceof JsonObject o) all.put(id, o);
            else GuidingWind.LOGGER.warn("Quest journey {}: not a JSON object, skipped", id);
        });
        all.putAll(config());
        set(all);
        if (!all.isEmpty()) GuidingWind.LOGGER.info("Quest journeys: {} file(s) loaded", all.size());
    }

    /** Also used by the tests. */
    public static void set(Map<ResourceLocation, JsonObject> all) {
        Journey.forgetMistakes();
        Map<ResourceLocation, List<JsonObject>> quests = new HashMap<>();
        all.forEach((id, json) -> {
            Journey.parse(json, id.toString()); // its mistakes are told when it is read, not in the middle of a game
            for (String k : List.of("quest", "quests"))
                for (String q : names(json.get(k))) {
                    ResourceLocation quest = quest(q);
                    if (quest == null) Journey.once(id.toString(), "\"" + q + "\" is not a quest id");
                    else quests.computeIfAbsent(quest, x -> new ArrayList<>()).add(json);
                }
        });
        files = Map.copyOf(all);
        byQuest = Map.copyOf(quests);
    }

    public static @Nullable JsonObject get(ResourceLocation id) {
        return files.get(id);
    }

    public static Set<ResourceLocation> ids() {
        return files.keySet();
    }

    /** The only file with this name, whatever its namespace (for places where ":" cannot be written). */
    static @Nullable JsonObject named(String path) {
        return files.entrySet().stream()
                .filter(e -> e.getKey().getPath().replaceAll("[^a-z0-9]", "_").equals(path))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse(null);
    }

    /** What the files say of this quest ({@code step} "": the whole quest), or null. */
    static @Nullable JsonObject of(ResourceLocation quest, String step) {
        JsonObject out = null;
        for (JsonObject o : byQuest.getOrDefault(quest, List.of())) {
            if (QuestTarget.text(o, "step").toLowerCase(Locale.ROOT).equals(step)) out = Journey.merge(out, o);
        }
        return out;
    }

    /** Are there files for one objective of this quest only. */
    static boolean about(ResourceLocation quest) {
        return byQuest.containsKey(quest);
    }

    /** "questlog:name", "ftbquests:1a2b..." or the bare id FTB Quests copies ("1A2B..."). */
    static @Nullable ResourceLocation quest(String raw) {
        String s = raw.trim().toLowerCase(Locale.ROOT);
        return ResourceLocation.tryParse(
                s.matches("[0-9a-f]{16}") ? "ftbquests:" + s : s.contains(":") ? s : "questlog:" + s);
    }

    private static List<String> names(@Nullable JsonElement element) {
        List<String> out = new ArrayList<>();
        if (element instanceof JsonArray array)
            array.forEach(x -> {
                if (x.isJsonPrimitive()) out.add(x.getAsString());
            });
        else if (element != null && element.isJsonPrimitive()) out.add(element.getAsString());
        return out;
    }

    private static Map<ResourceLocation, JsonObject> config() {
        Map<ResourceLocation, JsonObject> out = new HashMap<>();
        Path dir = FMLPaths.CONFIGDIR.get().resolve("guidingwind/quests");
        if (!Files.isDirectory(dir)) return out;
        try (var walk = Files.walk(dir)) {
            for (Path path :
                    walk.filter(f -> f.toString().endsWith(".json")).sorted().toList()) {
                String name = dir.relativize(path).toString().replace('\\', '/');
                ResourceLocation id = ResourceLocation.tryBuild("config", name.substring(0, name.length() - 5));
                if (id == null) {
                    GuidingWind.LOGGER.warn(
                            "Quest journey {}: use only small letters, digits, _ - . in the file name, skipped", name);
                    continue;
                }
                try {
                    out.put(id, JsonParser.parseString(Files.readString(path)).getAsJsonObject());
                } catch (Exception e) {
                    GuidingWind.LOGGER.warn("Quest journey {}: unreadable, skipped ({})", name, e.toString());
                }
            }
        } catch (IOException | UncheckedIOException e) {
            GuidingWind.LOGGER.warn("Quest journeys of the config folder could not be read", e);
        }
        return out;
    }
}
