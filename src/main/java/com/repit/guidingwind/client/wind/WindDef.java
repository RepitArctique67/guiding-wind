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

    public static WindDef parse(ResourceLocation id, JsonObject j) {
        JsonObject m = j.has("motion") ? j.getAsJsonObject("motion") : new JsonObject();
        JsonObject l = j.has("look") ? j.getAsJsonObject("look") : new JsonObject();
        List<String> contexts = new ArrayList<>();
        if (j.has("contexts")) for (var e : (JsonArray) j.get("contexts")) contexts.add(e.getAsString());
        String tint = l.has("tint") ? l.get("tint").getAsString().replace("#", "") : "FFFFFF";
        List<String> parts = new ArrayList<>();
        if (j.has("particles")) for (var e : (JsonArray) j.get("particles")) parts.add(e.getAsString());
        return new WindDef(
                id,
                str(j, "family", "air"),
                str(j, "style", "own"),
                str(j, "name", id.getPath()),
                List.copyOf(contexts),
                num(m, "length"),
                num(m, "lifetime"),
                num(m, "density"),
                m.has("speed") && m.get("speed").getAsDouble() <= 0 ? 0 : num(m, "speed"),
                l.has("height") ? num0(l, "height") : num0(m, "height"),
                num(l, "opacity"),
                Integer.parseInt(tint, 16) & 0xFFFFFF,
                l.has("light") ? Math.max(0, Math.min(15, l.get("light").getAsInt())) : 0,
                List.copyOf(parts),
                str(j, "subject", ""),
                j.has("guide") && j.get("guide").isJsonObject() ? j.getAsJsonObject("guide") : null);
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
                && opacity == 1
                && tint == 0xFFFFFF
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
        JsonObject j = new JsonObject(), m = new JsonObject(), l = new JsonObject();
        j.addProperty("name", name);
        j.addProperty("family", family);
        j.addProperty("style", style);
        JsonArray c = new JsonArray();
        contexts.forEach(c::add);
        j.add("contexts", c);
        m.addProperty("length", length);
        m.addProperty("lifetime", lifetime);
        m.addProperty("density", density);
        m.addProperty("speed", speed);
        j.add("motion", m);
        l.addProperty("opacity", opacity);
        l.addProperty("tint", String.format("#%06X", tint));
        l.addProperty("light", light);
        if (height != 0) l.addProperty("height", height);
        j.add("look", l);
        if (!subject.isEmpty()) j.addProperty("subject", subject);
        if (guide != null) j.add("guide", guide);
        if (!particles.isEmpty()) {
            JsonArray p = new JsonArray();
            particles.forEach(p::add);
            j.add("particles", p);
        }
        return j;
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
                0xFFFFFF,
                style.equals("firefly") || style.endsWith("_fire") ? 15 : 0,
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
