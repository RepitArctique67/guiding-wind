package com.repit.guidingwind.quest;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.repit.guidingwind.target.CompassTarget;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Where a quest leads. Read from the quest's own data, whatever mod it comes from: quest mods and their add-ons all write
 * an objective as named fields ("structure", "biome", "dimension", "entity", "position"...), so an objective this mod has
 * never heard of works as soon as it uses one of them.
 */
public sealed interface QuestTarget {
    /** A structure, a biome, or a tag of either. */
    record Place(CompassTarget target) implements QuestTarget {}
    /** A known position; no dimension: the one the player is in. */
    record Position(@Nullable ResourceLocation dimension, BlockPos pos) implements QuestTarget {}
    /** A creature, or "#tag" of creatures. */
    record Creature(String id) implements QuestTarget {}
    /** An item, or "#tag" of items. */
    record Thing(String id) implements QuestTarget {}
    /** Another dimension: led to what usually opens the way there. */
    record World(ResourceLocation id) implements QuestTarget {}

    /** Led there by default without asking; creatures, items and dimensions wait for the player (or for the quest to say so). */
    default boolean place() {
        return this instanceof Place || this instanceof Position;
    }

    default Component describe() {
        return switch (this) {
            case Place p -> p.target().displayName();
            case Position p -> Component.literal(p.pos().getX() + ", " + p.pos().getZ());
            case Creature c -> name(c.id(), false);
            case Thing t -> name(t.id(), true);
            case World w -> Component.translatableWithFallback(
                    "dimension." + w.id().toLanguageKey(), CompassTarget.pretty(w.id().getPath()));
        };
    }

    private static Component name(String id, boolean item) {
        ResourceLocation rl = ResourceLocation.tryParse(id.startsWith("#") ? id.substring(1) : id);
        if (rl == null) return Component.literal(id);
        if (id.startsWith("#")) return Component.literal(CompassTarget.clean(rl.getPath()));
        return item
                ? BuiltInRegistries.ITEM.get(rl).getDescription()
                : BuiltInRegistries.ENTITY_TYPE.get(rl).getDescription();
    }

    // ------------------------------------------------------------------ an objective's own data

    /** The most precise place the objective names, or null when it leads nowhere. */
    static @Nullable QuestTarget read(JsonObject json) {
        CompassTarget.Kind[] s = {CompassTarget.Kind.STRUCTURE, CompassTarget.Kind.STRUCTURE_TAG},
                b = {CompassTarget.Kind.BIOME, CompassTarget.Kind.BIOME_TAG};
        QuestTarget target = place(text(json, "structure"), s);
        if (target == null) target = position(json);
        if (target == null) target = place(text(json, "biome"), b);
        if (target == null) target = creature(json);
        if (target == null && id(text(json, "dimension")) instanceof ResourceLocation d) target = new World(d);
        if (target == null && item(json.get("item")) instanceof String i) target = new Thing(i);
        return target;
    }

    private static @Nullable QuestTarget place(String raw, CompassTarget.Kind[] kinds) {
        boolean tag = raw.startsWith("#");
        ResourceLocation id = id(tag ? raw.substring(1) : raw);
        return id == null ? null : new Place(new CompassTarget(kinds[tag ? 1 : 0], id));
    }

    private static @Nullable QuestTarget creature(JsonObject json) {
        for (String k : List.of(
                "entityTypeTag",
                "entity_type_tag",
                "entity_tag")) // a tag goes before the single creature some mods always write beside it
        if (id(text(json, k).replace("#", "")) instanceof ResourceLocation tag) return new Creature("#" + tag);
        String one = "";
        if (json.get("entity") instanceof JsonObject entry) one = text(entry, entry.has("id") ? "id" : "type");
        else if (json.has("entity")) one = text(json, "entity");
        else if (text(json, "observation_type").toUpperCase(Locale.ROOT).startsWith("ENTITY")) {
            one = text(json, "to_observe");
            if (text(json, "observation_type").toUpperCase(Locale.ROOT).endsWith("TAG") && !one.startsWith("#"))
                one = "#" + one;
        }
        boolean tag = one.startsWith("#");
        ResourceLocation id = id(tag ? one.substring(1) : one);
        return id == null || !tag && !BuiltInRegistries.ENTITY_TYPE.containsKey(id)
                ? null
                : new Creature((tag ? "#" : "") + id);
    }

    /** "position" (with a "size"), or the "bounds" of a box: its middle. */
    private static @Nullable QuestTarget position(JsonObject json) {
        int[] at = null;
        if (json.has("position")) {
            int[] p = numbers(json.get("position")), size = numbers(json.get("size"));
            if (p != null && p.length >= 3)
                at = size != null && size.length >= 3 ? new int[] {p[0] + size[0] / 2, p[1], p[2] + size[2] / 2} : p;
        } else if (json.has("bounds")) {
            int[] b = numbers(json.get("bounds"));
            if (b != null && b.length >= 6)
                at = new int[] {Math.floorDiv(b[0] + b[3], 2), Math.min(b[1], b[4]), Math.floorDiv(b[2] + b[5], 2)};
            else if (b != null && b.length >= 3) at = b;
        }
        if (at == null) return null;
        boolean any = json.get("ignore_dimension") instanceof JsonPrimitive p
                && (p.isBoolean() ? p.getAsBoolean() : p.getAsString().equals("1"));
        return new Position(any ? null : id(text(json, "dimension")), new BlockPos(at[0], at[1], at[2]));
    }

    /** [x, y, z...], "x y z...", {"x":, "y":, "z":} or a box with two corners named min/max, x1/x2; null if it is none of these. */
    static int @Nullable [] numbers(@Nullable JsonElement element) {
        try {
            if (element instanceof JsonArray array) {
                List<Integer> out = new ArrayList<>();
                for (JsonElement x : array) {
                    int[] in = x.isJsonPrimitive()
                            ? new int[] {(int) Math.floor(x.getAsDouble())}
                            : numbers(x); // two corners, each a list
                    if (in == null) return null;
                    for (int i : in) out.add(i);
                }
                return out.stream().mapToInt(i -> i).toArray();
            }
            if (element instanceof JsonObject json) {
                if (json.has("x") && json.has("y") && json.has("z") && !json.has("x2"))
                    return new int[] {
                        json.get("x").getAsInt(),
                        json.get("y").getAsInt(),
                        json.get("z").getAsInt()
                    };
                for (String[] k : new String[][] {
                    {"x1", "y1", "z1", "x2", "y2", "z2"},
                    {"minX", "minY", "minZ", "maxX", "maxY", "maxZ"},
                    {"min_x", "min_y", "min_z", "max_x", "max_y", "max_z"}
                }) {
                    if (!Arrays.stream(k).allMatch(json::has)) continue;
                    return Arrays.stream(k)
                            .mapToInt(n -> json.get(n).getAsInt())
                            .toArray();
                }
                return null;
            }
            if (element instanceof JsonPrimitive primitive && primitive.isString()) {
                String s =
                        primitive.getAsString().replaceAll("[^0-9,\\-\\s.]", "").trim();
                if (s.isEmpty()) return null;
                return Arrays.stream(s.split("[,\\s]+"))
                        .mapToInt(n -> (int) Math.floor(Double.parseDouble(n)))
                        .toArray();
            }
        } catch (RuntimeException ignored) { // not numbers
        }
        return null;
    }

    private static @Nullable String item(@Nullable JsonElement element) {
        String raw = element instanceof JsonObject json
                ? text(json, "id")
                : element != null && element.isJsonPrimitive() ? element.getAsString() : "";
        boolean tag = raw.startsWith("#");
        ResourceLocation id = id(tag ? raw.substring(1) : raw);
        return id == null || id.toString().equals("minecraft:air") || !tag && !BuiltInRegistries.ITEM.containsKey(id)
                ? null
                : (tag ? "#" : "") + id;
    }

    // ------------------------------------------------------------------ a target written for this mod

    List<String> TYPES = List.of("structure", "biome", "position", "entity", "item", "dimension");

    /** "target" and "target_type" of a journey. Without a type, it is looked up: a structure first. Null: nothing written, or not valid. */
    static @Nullable QuestTarget written(JsonObject json, @Nullable RegistryAccess registries) {
        JsonElement element = json.get("target");
        if (element == null || element.isJsonNull()) return null;
        String type = text(json, "target_type"),
                raw = element.isJsonPrimitive() ? element.getAsString().trim() : "";
        if (raw.isEmpty() && element.isJsonPrimitive()) return null;
        if (type.equals("position")
                || type.isEmpty()
                        && (!element.isJsonPrimitive()
                                || raw.matches("-?\\d+(\\.\\d+)?[,\\s]+-?\\d+(\\.\\d+)?[,\\s]+-?\\d+(\\.\\d+)?"))) {
            int[] n = numbers(element);
            return n == null || n.length < 3
                    ? null
                    : new Position(id(text(json, "dimension")), new BlockPos(n[0], n[1], n[2]));
        }
        boolean tag = raw.startsWith("#");
        ResourceLocation id = id(tag ? raw.substring(1) : raw);
        if (id == null) return null;
        if (type.isEmpty()) type = guess(id, tag, registries);
        return switch (type) {
            case "structure" -> new Place(
                    new CompassTarget(tag ? CompassTarget.Kind.STRUCTURE_TAG : CompassTarget.Kind.STRUCTURE, id));
            case "biome" -> new Place(
                    new CompassTarget(tag ? CompassTarget.Kind.BIOME_TAG : CompassTarget.Kind.BIOME, id));
            case "entity" -> tag || BuiltInRegistries.ENTITY_TYPE.containsKey(id)
                    ? new Creature(raw.startsWith("#") ? "#" + id : id.toString())
                    : null;
            case "item" -> tag || BuiltInRegistries.ITEM.containsKey(id)
                    ? new Thing(raw.startsWith("#") ? "#" + id : id.toString())
                    : null;
            case "dimension" -> new World(id);
            default -> null;
        };
    }

    private static String guess(ResourceLocation id, boolean tag, @Nullable RegistryAccess registries) {
        if (registries == null) return "structure";
        var structures = registries.registryOrThrow(Registries.STRUCTURE);
        var biomes = registries.registryOrThrow(Registries.BIOME);
        if (tag) {
            if (structures.getTagNames().anyMatch(t -> t.location().equals(id))) return "structure";
            if (biomes.getTagNames().anyMatch(t -> t.location().equals(id))) return "biome";
            if (BuiltInRegistries.ENTITY_TYPE.getTagNames().anyMatch(t -> t.location()
                    .equals(id))) return "entity";
            return BuiltInRegistries.ITEM.getTagNames().anyMatch(t -> t.location()
                            .equals(id))
                    ? "item"
                    : "structure";
        }
        if (structures.containsKey(id)) return "structure";
        if (biomes.containsKey(id)) return "biome";
        if (BuiltInRegistries.ENTITY_TYPE.containsKey(id)) return "entity";
        return BuiltInRegistries.ITEM.containsKey(id) ? "item" : "structure";
    }

    static String text(JsonObject o, String k) {
        return o.get(k) instanceof JsonPrimitive p ? p.getAsString().trim() : "";
    }

    private static @Nullable ResourceLocation id(String s) {
        return s.isEmpty() ? null : ResourceLocation.tryParse(s);
    }
}
