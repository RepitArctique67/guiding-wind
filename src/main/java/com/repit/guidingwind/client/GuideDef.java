package com.repit.guidingwind.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.client.wind.WindDef;
import com.repit.guidingwind.client.wind.WindObjects;
import com.repit.guidingwind.client.wind.WindPacks;
import com.repit.guidingwind.client.wind.WindRules;
import com.repit.guidingwind.quest.Journey;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Who guides and how. Either a wind of a pack that has a {@code guide} part (chosen by its id), or any creature or model
 * with the player's own settings. {@code subject} may list several choices separated by {@code |}: the first one that can be
 * drawn here is used.
 *
 * @param moves      what it can do besides walking: swim, water_walk, lava_walk, glide; "walk" alone: nothing else; empty: what suits the creature
 * @param light      around it: -1 = only if it holds something that shines, 0 = never, else how bright
 * @param holds      the id of an item in its hand, or empty
 * @param animations for an animated model, the animation of each motion (walk, run, swim, glide, water_walk, lava_walk, jump, idle)
 * @param effects    the particles of each motion, written like those of a wind
 */
public record GuideDef(
        String subject,
        List<String> moves,
        double nearest,
        double farthest,
        double faster,
        double liveliness,
        double size,
        boolean ghost,
        boolean across,
        int light,
        String holds,
        Map<String, String> animations,
        Map<String, List<String>> effects) {
    public static final List<String> MOVES = List.of("swim", "water_walk", "lava_walk", "glide");
    /** Set by the server for one journey (a quest): who guides, instead of the player's choice; null: the player's choice. */
    static @Nullable String imposed;

    /** The choice in force: the server's for this journey, else the player's. Empty: the wind. */
    public static String chosen() {
        if (imposed != null && !imposed.isBlank()) return imposed.trim(); // a quest's guide goes everywhere
        String all = ClientConfig.GUIDE.get().trim(), place = WindGuide.steadyPlace();
        return !all.isEmpty() && GuideAccess.fits(all, place) ? all : chosenFor(place);
    }

    /** The creature chosen for this kind of place only; empty: its wind. */
    public static String chosenFor(String place) {
        for (String s : ClientConfig.GUIDE_PLACES.get().split(",")) {
            int eq = s.indexOf('=');
            if (eq > 0 && s.substring(0, eq).trim().equals(place)) {
                String g = s.substring(eq + 1).trim();
                return GuideAccess.fits(g, place) ? g : ""; // kept to other places since: its wind here
            }
        }
        return "";
    }

    /** Chooses it (empty: the wind again). */
    public static void chooseFor(String place, String guide) {
        if (!guide.isEmpty() && !GuideAccess.fits(guide, place)) return; // the guide is kept to other places
        StringBuilder sb = new StringBuilder();
        for (String p : WindPacks.PLACES) {
            String g = p.equals(place) ? guide : chosenFor(p);
            if (!g.isEmpty())
                sb.append(sb.isEmpty() ? "" : ",").append(p).append('=').append(g);
        }
        ClientConfig.GUIDE_PLACES.set(sb.toString());
        ClientConfig.SPEC.save();
    }

    /** The guide of this choice, or null for the wind (also when nothing of it can be drawn). */
    public static @Nullable GuideDef of(String choice) {
        if (choice.isEmpty() || choice.equals("wind")) return null;
        JsonObject whole = JourneyStyle.written(choice);
        if (whole != null) {
            GuideDef d = parse(JourneyStyle.text(whole, "subject"), whole);
            return banned(d.subject()) || d.usable() == null || banned(d.usable()) ? null : d;
        }
        var poster = GuideAccess.poster(choice);
        ResourceLocation id = ResourceLocation.tryParse(choice);
        WindDef pack = poster != null || id == null ? null : WindPacks.all().get(id);
        GuideDef guide = poster != null
                ? poster(poster)
                : pack != null && pack.guide() != null ? parse(pack.subject(), pack.guide()) : mine(choice);
        // in survival: earned first (a quest's own guide always comes)
        if (!choice.equals(imposed) && !GuideAccess.allowed(choice)) return null;
        return banned(choice) || guide.usable() == null || banned(guide.usable()) ? null : guide;
    }

    /** The creature or model of a guide written whole. */
    public static String subject(String choice) {
        JsonObject whole = JourneyStyle.written(choice);
        return whole == null
                ? choice
                : JourneyStyle.text(whole, "subject").split("\\|")[0].trim();
    }

    /** The server's banned winds also name guides: by id, or "guide" for all of them. */
    private static boolean banned(String id) {
        return WindRules.blacklist.contains("guide") || WindRules.blacklist.contains(id);
    }

    /** The guide of a pack, as its file says. */
    static GuideDef packed(String id) {
        WindDef w = WindPacks.all().get(ResourceLocation.parse(id));
        return parse(w.subject(), w.guide());
    }

    GuideDef with(Map<String, String> animations, Map<String, List<String>> effects) {
        return new GuideDef(
                subject,
                moves,
                nearest,
                farthest,
                faster,
                liveliness,
                size,
                ghost,
                across,
                light,
                holds,
                animations,
                effects);
    }

    /** Its settings become the player's, to be changed on the page. */
    void toConfig() {
        ClientConfig.GUIDE_MOVES.set(String.join(",", moves));
        ClientConfig.GUIDE_NEAREST.set(nearest);
        ClientConfig.GUIDE_FARTHEST.set(farthest);
        ClientConfig.GUIDE_FASTER.set(faster);
        ClientConfig.GUIDE_LIVELINESS.set(liveliness);
        ClientConfig.GUIDE_SIZE.set(size);
        ClientConfig.GUIDE_GHOST.set(ghost);
        ClientConfig.GUIDE_ACROSS.set(across);
        ClientConfig.GUIDE_LIGHT.set(light);
        ClientConfig.GUIDE_HOLDS.set(holds);
    }

    /** A creature or a model with the player's own settings. */
    public static GuideDef mine(String subject) {
        List<String> moves = new ArrayList<>();
        for (String m : ClientConfig.GUIDE_MOVES.get().split(",")) if (!m.isBlank()) moves.add(m.trim());
        return new GuideDef(
                subject,
                moves,
                ClientConfig.GUIDE_NEAREST.get(),
                ClientConfig.GUIDE_FARTHEST.get(),
                ClientConfig.GUIDE_FASTER.get(),
                ClientConfig.GUIDE_LIVELINESS.get(),
                ClientConfig.GUIDE_SIZE.get(),
                ClientConfig.GUIDE_GHOST.get(),
                ClientConfig.GUIDE_ACROSS.get(),
                ClientConfig.GUIDE_LIGHT.get(),
                ClientConfig.GUIDE_HOLDS.get().trim(),
                Map.of(),
                Map.of());
    }

    public static GuideDef parse(String subject, JsonObject json) {
        List<String> moves = new ArrayList<>();
        for (String m : strings(json.get("moves"))) {
            if (MOVES.contains(m) || m.equals("walk")) moves.add(m); // "walk" alone: nothing else
            else GuidingWind.LOGGER.warn("Guide {}: unknown move {}, ignored", subject, m);
        }
        Map<String, String> animations = new LinkedHashMap<>();
        if (json.get("animations") instanceof JsonObject a)
            a.entrySet()
                    .forEach(e ->
                            strings(e.getValue()).stream().findFirst().ifPresent(v -> animations.put(e.getKey(), v)));
        Map<String, List<String>> effects = new LinkedHashMap<>();
        if (json.get("effects") instanceof JsonObject a)
            a.entrySet().forEach(e -> effects.put(e.getKey(), strings(e.getValue())));
        double near = num(json, "nearest", 4, 1.5, 32);
        return new GuideDef(
                subject,
                moves,
                near,
                Math.max(near + 2, num(json, "farthest", 12, 4, 64)),
                num(json, "faster", 1.1, 1, 3),
                num(json, "liveliness", 1, 0, 2),
                num(json, "size", 1, 0.1, 5),
                yes(json, "ghost"),
                yes(json, "across"),
                (int) num(json, "light", -1, -1, 15),
                String.join("", strings(json.get("holds"))).trim(),
                animations,
                effects);
    }

    // A guide may come from a pack written by hand or from another player: what is not of the right kind counts as
    // absent.

    /** The texts of a list, or a single one; anything else is left out. */
    static List<String> strings(@Nullable JsonElement element) {
        List<String> out = new ArrayList<>();
        if (element instanceof JsonArray l)
            l.forEach(x -> {
                if (x.isJsonPrimitive()) out.add(x.getAsString());
            });
        else if (element != null && element.isJsonPrimitive()) out.add(element.getAsString());
        return out;
    }

    private static boolean yes(JsonObject j, String k) {
        return j.get(k) instanceof JsonPrimitive p && p.isBoolean() && p.getAsBoolean();
    }

    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        JsonArray movesJson = new JsonArray();
        moves.forEach(movesJson::add);
        if (!moves.isEmpty()) json.add("moves", movesJson);
        json.addProperty("nearest", nearest);
        json.addProperty("farthest", farthest);
        json.addProperty("faster", faster);
        json.addProperty("liveliness", liveliness);
        json.addProperty("size", size);
        json.addProperty("ghost", ghost);
        json.addProperty("across", across);
        json.addProperty("light", light);
        if (!holds.isEmpty()) json.addProperty("holds", holds);
        if (!animations.isEmpty()) {
            JsonObject a = new JsonObject();
            animations.forEach(a::addProperty);
            json.add("animations", a);
        }
        if (!effects.isEmpty()) {
            JsonObject a = new JsonObject();
            effects.forEach((k, v) -> {
                JsonArray l = new JsonArray();
                v.forEach(l::add);
                a.add(k, l);
            });
            json.add("effects", a);
        }
        return json;
    }

    /** The item it holds (empty: none, or not installed). */
    ItemStack held() {
        ResourceLocation id = holds.isEmpty() ? null : ResourceLocation.tryParse(holds);
        return id == null ? ItemStack.EMPTY : new ItemStack(BuiltInRegistries.ITEM.get(id));
    }

    /** How much light an item gives once placed (lamps, torches... of any mod). */
    public static int shines(Item item) {
        return item instanceof BlockItem b ? b.getBlock().defaultBlockState().getLightEmission() : 0;
    }

    /** The light around it now: softer than the lamp itself. */
    int glow() {
        return light >= 0 ? light : Math.min(9, shines(held().getItem()) * 2 / 3);
    }

    private static double num(JsonObject json, String k, double d, double min, double max) {
        if (!(json.get(k) instanceof JsonPrimitive p) || !p.isNumber()) return d;
        double v = p.getAsDouble();
        return Double.isFinite(v) ? Math.max(min, Math.min(max, v)) : d;
    }

    /** The first choice of the subject that works here: a model, or the id of a living creature. */
    public @Nullable String usable() {
        for (String c : subject.split("\\|")) {
            String s = c.trim();
            if (MobGuide.failed(s)) continue;
            if (s.startsWith("gecko:") || s.startsWith("model:")) {
                if (WindObjects.usable(WindDef.neutral("ally").withSubject(s)) != null) return s;
            } else if (creature(s) != null) return s;
        }
        return null;
    }

    public static @Nullable EntityType<?> creature(String id) {
        ResourceLocation rl = id.isEmpty() ? null : ResourceLocation.tryParse(id);
        return rl != null
                        && BuiltInRegistries.ENTITY_TYPE.containsKey(rl)
                        && creature(BuiltInRegistries.ENTITY_TYPE.get(rl))
                ? BuiltInRegistries.ENTITY_TYPE.get(rl)
                : null;
    }

    public static boolean creature(EntityType<?> t) {
        return t != EntityType.PLAYER && t != EntityType.ARMOR_STAND && DefaultAttributes.hasSupplier(t);
    }

    /** A poster's guide: its settings, the item it holds. */
    static GuideDef poster(GuideAccess.Poster poster) {
        GuideDef guide = parse(poster.subject(), poster.settings());
        String held = poster.held().isEmpty()
                ? ""
                : BuiltInRegistries.ITEM.getKey(poster.held().getItem()).toString();
        return new GuideDef(
                guide.subject(),
                guide.moves(),
                guide.nearest(),
                guide.farthest(),
                guide.faster(),
                guide.liveliness(),
                guide.size(),
                guide.ghost(),
                guide.across(),
                guide.light(),
                held,
                guide.animations(),
                guide.effects());
    }

    /** How to call this choice in the book. */
    public static Component name(String choice) {
        JsonObject whole = JourneyStyle.written(choice);
        if (whole != null)
            return JourneyStyle.text(whole, "name").isBlank()
                    ? name(JourneyStyle.text(whole, "subject"))
                    : Journey.say(JourneyStyle.text(whole, "name"));
        var poster = GuideAccess.poster(choice);
        if (poster != null) return poster.name().isEmpty() ? name(poster.subject()) : Component.literal(poster.name());
        if (choice.startsWith(GuideAccess.POSTER)) return Component.translatable("screen.guidingwind.guides.gone");
        ResourceLocation id = choice.isEmpty() ? null : ResourceLocation.tryParse(choice);
        WindDef pack = id == null ? null : WindPacks.all().get(id);
        if (pack != null && pack.guide() != null) return Component.literal(pack.name());
        if (choice.isEmpty() || choice.equals("wind")) return Component.translatable("guidingwind.wind.own");
        var type = creature(choice.split("\\|")[0].trim());
        return type != null
                ? type.getDescription()
                : Component.literal(
                        choice.substring(choice.lastIndexOf('/') + 1).replaceFirst(".*:", ""));
    }
}
