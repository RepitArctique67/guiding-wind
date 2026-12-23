package com.repit.guidingwind.client.wind;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * One wind type, read from a pack ({@code assets/<namespace>/guidingwind/winds/<id>.json}). The pack gives the look and
 * the settings; the mod's engine for its family moves it. Every number is a multiplier of the built-in look (1 = as is).
 *
 * @param style    the renderer it uses: own, own_fire, windy, windy_fire, firefly, bubble, footprint
 * @param contexts where it may guide: outdoor, cave, water, hot
 * @param light    light it gives off, 0 to 15 (15: glows in the dark)
 * @param tint     RGB colour multiplied on the sprite (0xFFFFFF: none)
 * @param speed    how fast it moves forward (1: the wind's pace, 0: it stays in place)
 * @param particles for a wind made of other particles (style "custom"), mixed: ids, with settings if needed ({@link WindParticles})
 * @param guide    for a creature or a model that leads the player on foot: how it does ({@link com.repit.guidingwind.client.GuideDef}), or null
 * @param subject  3D family: the block or item that tumbles; ally family: the creature (any mod's id)
 */
public record WindDef(
        ResourceLocation id,
        String family,
        String style,
        String name,
        List<String> contexts,
        double length,
        double lifetime,
        double density,
        double speed,
        double height,
        double opacity,
        int tint,
        int light,
        List<String> particles,
        String subject,
        @Nullable JsonObject guide) {
    /** White: the sprite keeps its own colours. */
    public static final int NO_TINT = 0xFFFFFF;
    /** The most a wind can be raised, in blocks. */
    public static final double MAX_HEIGHT = 16;

    public static WindDef parse(ResourceLocation id, JsonObject json) {
        JsonObject motion = json.has("motion") ? json.getAsJsonObject("motion") : new JsonObject();
        JsonObject look = json.has("look") ? json.getAsJsonObject("look") : new JsonObject();
        List<String> contexts = new ArrayList<>();
        if (json.has("contexts")) for (var e : (JsonArray) json.get("contexts")) contexts.add(e.getAsString());
        String tint = look.has("tint") ? look.get("tint").getAsString().replace("#", "") : "FFFFFF";
        List<String> parts = new ArrayList<>();
        if (json.has("particles")) for (var e : (JsonArray) json.get("particles")) parts.add(e.getAsString());
        return new WindDef(
                id,
                str(json, "family", "air"),
                str(json, "style", "own"),
                str(json, "name", id.getPath()),
                List.copyOf(contexts),
                num(motion, "length"),
                num(motion, "lifetime"),
                num(motion, "density"),
                motion.has("speed") && motion.get("speed").getAsDouble() <= 0 ? 0 : num(motion, "speed"),
                Math.clamp(look.has("height") ? num0(look, "height") : num0(motion, "height"), 0, MAX_HEIGHT),
                num(look, "opacity"),
                Integer.parseInt(tint, 16) & 0xFFFFFF,
                look.has("light") ? Math.max(0, Math.min(15, look.get("light").getAsInt())) : 0,
                List.copyOf(parts),
                str(json, "subject", ""),
                json.has("guide") && json.get("guide").isJsonObject() ? json.getAsJsonObject("guide") : null);
    }

    /** Same wind, other settings (the workshop's sliders). */
    public WindDef with(
            double length, double lifetime, double density, double speed, double opacity, int tint, int light) {
        return new WindDef(
                id,
                family,
                style,
                name,
                contexts,
                length,
                lifetime,
                density,
                speed,
                height,
                opacity,
                tint & 0xFFFFFF,
                Math.max(0, Math.min(15, light)),
                particles,
                subject,
                guide);
    }

    /** Same wind, another model or creature. */
    public WindDef withSubject(String subject) {
        return new WindDef(
                id, family, style, name, contexts, length, lifetime, density, speed, height, opacity, tint, light,
                particles, subject, guide);
    }

    /** Same wind, blowing this many blocks higher. */
    public WindDef withHeight(double height) {
        return new WindDef(
                id, family, style, name, contexts, length, lifetime, density, speed, height, opacity, tint, light,
                particles, subject, guide);
    }

    /** Same wind, another name. */
    WindDef withName(String name) {
        return new WindDef(
                id, family, style, name, contexts, length, lifetime, density, speed, height, opacity, tint, light,
                particles, subject, guide);
    }

    WindDef withGuide(String name, String subject, JsonObject guide) {
        return new WindDef(
                id, "ally", "guide", name, contexts, length, lifetime, density, speed, height, opacity, tint, light,
                particles, subject, guide);
    }

    /** Same settings, filed under another style. */
    WindDef as(String style) {
        return style.equals(this.style)
                ? this
                : new WindDef(
                        id, family, style, name, contexts, length, lifetime, density, speed, height, opacity, tint,
                        light, particles, subject, guide);
    }

    /** Nothing changed from the built-in look. */
    boolean plain() {
        return length == 1
                && lifetime == 1
                && density == 1
                && speed == 1
                && height == 0
                && opacity == 1
                && tint == NO_TINT
                && light == neutral(style).light;
    }

    /** Same wind, made of these particles (the particle browser's mix). */
    public WindDef withParticles(List<String> ids) {
        return new WindDef(
                id,
                family,
                style,
                name,
                contexts,
                length,
                lifetime,
                density,
                speed,
                height,
                opacity,
                tint,
                light,
                List.copyOf(ids),
                subject,
                guide);
    }

    /** As written in a pack file. */
    public JsonObject toJson() {
        JsonObject json = new JsonObject(), motion = new JsonObject(), look = new JsonObject();
        json.addProperty("name", name);
        json.addProperty("family", family);
        json.addProperty("style", style);
        JsonArray contextsJson = new JsonArray();
        contexts.forEach(contextsJson::add);
        json.add("contexts", contextsJson);
        motion.addProperty("length", length);
        motion.addProperty("lifetime", lifetime);
        motion.addProperty("density", density);
        motion.addProperty("speed", speed);
        json.add("motion", motion);
        look.addProperty("opacity", opacity);
        look.addProperty("tint", String.format("#%06X", tint));
        look.addProperty("light", light);
        if (height != 0) look.addProperty("height", height);
        json.add("look", look);
        if (!subject.isEmpty()) json.addProperty("subject", subject);
        if (guide != null) json.add("guide", guide);
        if (!particles.isEmpty()) {
            JsonArray p = new JsonArray();
            particles.forEach(p::add);
            json.add("particles", p);
        }
        return json;
    }

    /** The built-in look, unchanged (used when no pack defines a style). */
    public static WindDef neutral(String style) {
        return new WindDef(
                id(style),
                "air",
                style,
                style,
                List.of(),
                1,
                1,
                1,
                1,
                0,
                1,
                NO_TINT,
                style.equals("firefly") || style.equals("bubble") || style.endsWith("_fire") ? 15 : 0,
                List.of(),
                style.equals("tumbleweed") ? "minecraft:dead_bush" : style.equals("ally") ? "minecraft:allay" : "",
                null);
    }

    private static String str(JsonObject j, String k, String d) {
        return j.has(k) ? j.get(k).getAsString() : d;
    }

    /** A pack may give a mix any name; one that cannot be an id is only used as a name. */
    static ResourceLocation id(String style) {
        ResourceLocation id = ResourceLocation.tryBuild("guidingwind", style);
        return id != null
                ? id
                : ResourceLocation.fromNamespaceAndPath(
                        "guidingwind", "custom_" + Integer.toHexString(style.hashCode()));
    }

    private static double num(JsonObject j, String k) {
        double v = j.has(k) ? j.get(k).getAsDouble() : 1;
        return Double.isFinite(v) ? Math.max(0.05, Math.min(10, v)) : 1;
    }

    private static double num0(JsonObject j, String k) {
        double v = j.has(k) ? j.get(k).getAsDouble() : 0;
        return Double.isFinite(v) ? v : 0;
    }
}
