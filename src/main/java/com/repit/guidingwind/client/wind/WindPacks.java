package com.repit.guidingwind.client.wind;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.client.ClientConfig;
import com.repit.guidingwind.client.JourneyStyle;
import com.repit.guidingwind.client.SafeFile;
import com.repit.guidingwind.client.WindGuide;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.fml.loading.FMLPaths;

/**
 * Wind packs: every {@code guidingwind/winds/*.json} of every active resource pack (the mod's own built-in winds first,
 * then any pack that overrides or adds one). Read on each resource reload; a broken file is skipped with a warning.
 * Purely client side: the server never needs the packs.
 */
public final class WindPacks extends SimplePreparableReloadListener<Map<ResourceLocation, WindDef>> {
    public static final WindPacks INSTANCE = new WindPacks();
    private static volatile Map<ResourceLocation, WindDef> winds = Map.of();
    /** The wind used for each built-in style (by its style name). */
    private static volatile Map<String, WindDef> byStyle = Map.of();

    /** All loaded winds, by id. */
    public static Map<ResourceLocation, WindDef> all() {
        return winds;
    }

    /** This wind as the player set it, without the server's cap: what is shown to be changed, saved and exported. */
    public static WindDef raw(String style) {
        WindDef d = OVERRIDES.get(WindSkin.base(style));
        return d == null ? packOf(style) : d;
    }

    /** The wind that draws a built-in style (the pack's version if one defines it, else the unchanged look). */
    public static WindDef of(String style) {
        WindDef quest = JourneyStyle.wind();
        WindDef wind = quest != null && WindSkin.base(quest.style()).equals(WindSkin.base(style))
                ? quest.as(style)
                : raw(style);
        double cap = WindRules.maxDensity; // the server's density cap
        return wind.density() > cap
                ? wind.with(
                        wind.length(), wind.lifetime(), cap, wind.speed(), wind.opacity(), wind.tint(), wind.light())
                : wind;
    }

    /** Reads the winds and the guides again, and nothing else: no full reload of the game's resources. */
    public static void refresh() {
        var mc = Minecraft.getInstance();
        INSTANCE.apply(
                INSTANCE.prepare(mc.getResourceManager(), mc.getProfiler()), mc.getResourceManager(), mc.getProfiler());
    }

    @Override
    protected Map<ResourceLocation, WindDef> prepare(ResourceManager manager, ProfilerFiller profiler) {
        Map<ResourceLocation, WindDef> out = new HashMap<>();
        manager.listResources("guidingwind/winds", p -> p.getPath().endsWith(".json"))
                .forEach((file, res) -> {
                    String path = file.getPath();
                    ResourceLocation id = ResourceLocation.fromNamespaceAndPath(
                            file.getNamespace(), path.substring("guidingwind/winds/".length(), path.length() - 5));
                    try (Reader r = res.openAsReader()) {
                        out.put(id, WindDef.parse(id, JsonParser.parseReader(r).getAsJsonObject()));
                    } catch (Exception e) {
                        GuidingWind.LOGGER.warn("Wind pack {}: unreadable, skipped ({})", file, e.toString());
                    }
                });
        return out;
    }

    @Override
    protected void apply(Map<ResourceLocation, WindDef> loaded, ResourceManager manager, ProfilerFiller profiler) {
        winds = Map.copyOf(loaded);
        Map<String, WindDef> styles = new HashMap<>();
        // The mod's own definition of a style first; another pack's wind using that style only if it is the sole one.
        // Always in the same order: the file named after the style, then the others of ours, then those of other packs.
        loaded.values().stream()
                .sorted(Comparator.comparing(
                                (WindDef d) -> !d.id().getNamespace().equals("guidingwind"))
                        .thenComparing(d -> !d.id().getPath().equals(d.style()))
                        .thenComparing(WindDef::id))
                .forEach(d -> styles.putIfAbsent(d.style(), d));
        byStyle = Map.copyOf(styles);
        loadTweaks();
        WindObjects.reloaded();
        WindPreview3D.reloaded();
        GuidingWind.LOGGER.info("Wind packs: {} wind(s) loaded", loaded.size());
    }

    // ------------------------------------------------------------------ the player's own settings (wind workshop)

    /** The player's tweaks, by style: applied at once (every new particle reads them), kept in config/guidingwind-winds.json. */
    private static final Map<String, WindDef> OVERRIDES = new ConcurrentHashMap<>();

    private static boolean loaded;

    /** The pack's own version of a style, without the player's tweaks. */
    public static WindDef packOf(String style) {
        WindDef wind = byStyle.get(style);
        if (wind == null) wind = WindDef.neutral(style);
        String twin = WindSkin.twin(style); // a pack made for our sprites also sets Windy's, and the other way round
        if (twin != null
                && wind.plain()
                && byStyle.containsKey(twin)
                && !byStyle.get(twin).plain()) return byStyle.get(twin).as(style);
        return wind;
    }

    /** The wind chosen for each place; none: the mod picks. */
    private static final Map<String, String> CHOICE = new ConcurrentHashMap<>();

    public static final List<String> PLACES = List.of("outdoor", "cave", "water", "hot");

    /** The wind the player chose for this place, or null: the mod picks. */
    public static String chosen(String place) {
        String s = CHOICE.get(place);
        return s == null || banned(s) ? null : WindSkin.draw(s); // a wind the server bans: back to the mod's pick
    }

    /** The wind that leads here now: a quest's for this journey, else the player's; null: the mod picks. */
    public static String now(String place) {
        WindDef quest = JourneyStyle.wind();
        if (quest == null
                || !quest.contexts().isEmpty() && !quest.contexts().contains(place)
                || WindRules.banned(quest.style())) return chosen(place);
        return WindSkin.draw(quest.style());
    }

    /** A quest's wind, kept apart from the player's own mixes. */
    public static WindDef forQuest(WindDef d) {
        return custom(d.style()) || !d.particles().isEmpty() ? d.as("custom_quest") : d.as(WindSkin.base(d.style()));
    }

    /** A style there is something to draw with. */
    public static boolean known(String style) {
        return !style.equals("footprint")
                && (byStyle.containsKey(style)
                        || List.of("own", "own_fire", "firefly", "bubble", "dust_ball", "mist", "tumbleweed", "ally")
                                .contains(style));
    }

    /** The wind of this place, chosen or not. */
    static String used(String place) {
        String s = chosen(place);
        return s != null ? s : WindGuide.automatic(place);
    }

    /** The places where this wind blows now. */
    static List<String> placesOf(String style) {
        return PLACES.stream()
                .filter(p -> WindSkin.base(used(p)).equals(WindSkin.base(style)))
                .toList();
    }

    /** The player's settings of this wind (null: none), to put back later. */
    static WindDef changes(String style) {
        return OVERRIDES.get(WindSkin.base(style));
    }

    static void restore(String style, WindDef before) {
        if (before == null) OVERRIDES.remove(WindSkin.base(style));
        else OVERRIDES.put(WindSkin.base(style), before);
    }

    private static boolean banned(String s) {
        return WindRules.banned(WindSkin.draw(s));
    }

    public static void choose(String place, String style) {
        if (style == null) CHOICE.remove(place);
        else CHOICE.put(place, WindSkin.base(style));
    }

    public static void tweak(WindDef d) {
        String b = WindSkin.base(d.style());
        OVERRIDES.put(b, d.as(b));
    }

    /** The settings of this wind, back as they came; where it is used does not change. */
    public static void reset(String style) {
        if (mine(style)) OVERRIDES.computeIfPresent(style, (s, d) -> plain(d));
        else OVERRIDES.remove(WindSkin.base(style));
    }

    /** A mix keeps its name and its particles. */
    private static WindDef plain(WindDef d) {
        return WindDef.neutral(d.style()).withName(d.name()).withParticles(d.particles());
    }

    // ---- the player's own mixes of particles: "custom", then "custom_2", "custom_3"... each with its name and
    // settings

    public static boolean custom(String style) {
        return style.equals("custom") || style.startsWith("custom_");
    }

    /** Every mix, the player's first, then those of packs. */
    public static List<String> customs() {
        List<String> out = new ArrayList<>(OVERRIDES.keySet().stream()
                .filter(WindPacks::custom)
                .sorted(Comparator.comparingInt(String::length).thenComparing(s -> s))
                .toList());
        for (var wind : byStyle.values()) // one exported from here is not shown twice
        if (custom(wind.style())
                    && !out.contains(wind.style())
                    && out.stream()
                            .map(WindPacks::of)
                            .noneMatch(o -> o.name().equals(wind.name())
                                    && o.particles().equals(wind.particles()))) out.add(wind.style());
        return out;
    }

    /** A new, empty mix. */
    public static String newCustom() {
        String s = "custom";
        for (int n = 2; OVERRIDES.containsKey(s) || byStyle.containsKey(s); n++) s = "custom_" + n;
        OVERRIDES.put(s, WindDef.neutral(s));
        return s;
    }

    /** A creature that leads does this better: only shown to whoever already uses it. */
    public static boolean former(String style) {
        return style.equals("ally") && !CHOICE.containsValue("ally") && !OVERRIDES.containsKey("ally");
    }

    /** Can it be deleted here: the player's own, not a pack's. */
    static boolean mine(String style) {
        return custom(style) && OVERRIDES.containsKey(style);
    }

    /** Throws away a mix of the player's (from the book). */
    public static void forget(String style) {
        if (mine(style)) delete(style);
    }

    /** Deletes a mix; the places that used it go back to automatic. */
    static void delete(String style) {
        OVERRIDES.remove(style);
        CHOICE.values().removeIf(style::equals);
    }

    /** What to call a wind: a mix has the name its maker gave it. */
    public static Component name(String style) {
        if (!custom(style)) return Component.translatable("guidingwind.wind." + style);
        String n = of(style).name();
        if (!n.isBlank() && !n.equals(style)) return Component.literal(n);
        var base = Component.translatable("guidingwind.wind.custom");
        return style.equals("custom") ? base : base.append(" " + style.substring(7));
    }

    /** Every change of every wind, and every place choice: back to the packs as they come. The mixes stay, with plain settings. */
    public static void resetAll() {
        OVERRIDES.keySet().removeIf(s -> !custom(s));
        OVERRIDES.replaceAll((s, d) -> plain(d));
        CHOICE.clear();
    }

    private static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve("guidingwind-winds.json");
    }

    public static void save() {
        JsonObject all = new JsonObject();
        OVERRIDES.forEach((style, d) -> all.add(style, d.toJson()));
        JsonObject choice = new JsonObject();
        CHOICE.forEach(choice::addProperty);
        all.add("_choice", choice);
        SafeFile.write(file(), new GsonBuilder().setPrettyPrinting().create().toJson(all));
    }

    private static void loadTweaks() {
        if (loaded) return;
        loaded = true;
        String former = ClientConfig.formerStyle; // an option of older versions, now My winds
        if (former != null) {
            if (former.equals("WIND")) for (String p : List.of("cave", "water")) CHOICE.put(p, "own");
            else CHOICE.put("outdoor", "firefly");
        }
        Exception wrong = null;
        try {
            if (!Files.isRegularFile(file())) return;
            var all = JsonParser.parseString(Files.readString(file())).getAsJsonObject();
            if (all.get("_choice") instanceof JsonObject chosen)
                for (var e : chosen.entrySet())
                    if (e.getValue().isJsonPrimitive())
                        CHOICE.put(e.getKey(), WindSkin.base(e.getValue().getAsString()));
            String everywhere = CHOICE.remove("default"); // older files: it filled the places without a choice
            if (everywhere != null) PLACES.forEach(p -> CHOICE.putIfAbsent(p, everywhere));
            CHOICE.values().removeIf("footprint"::equals); // never had any effect

            for (var entry : all.entrySet()) {
                if (entry.getKey().startsWith("_")) continue;
                try {
                    var wind = WindDef.parse(
                            WindDef.id(entry.getKey()), entry.getValue().getAsJsonObject());
                    // Older files keep our wind and Windy's apart: the one drawn here wins.
                    String b = WindSkin.base(wind.style());
                    if (wind.style().equals(WindSkin.draw(b)) || !OVERRIDES.containsKey(b))
                        OVERRIDES.put(b, wind.as(b));
                } catch (RuntimeException one) { // this wind only
                    wrong = one;
                }
            }
        } catch (Exception e) {
            wrong = e;
        }
        if (wrong != null) SafeFile.keep(file(), wrong);
    }

    private WindPacks() {}
}
