package com.repit.guidingwind.quest;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.repit.guidingwind.GuidingWind;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.common.TranslatableEnum;
import org.jetbrains.annotations.Nullable;

/**
 * What a quest (or a reward, a command, a file) asks of a journey, whatever the quest mod: the same words everywhere.
 *
 * @param mode     how it begins; null: not said
 * @param trail    "", "wind", "footprints" or "dark"
 * @param takeover it may take the place of a journey already going on, which comes back afterwards
 * @param arrival  how close counts as arrived, in blocks; 0: as usual
 * @param message  said when it begins; {@code arrived}: when it ends
 */
public record Journey(
        @Nullable Mode mode,
        JourneyLook look,
        String trail,
        boolean takeover,
        int arrival,
        String message,
        String arrived) {

    /** AUTO begins by itself, ASK offers it in the chat, MANUAL waits in the book's Missions, OFF is never guided. */
    public enum Mode implements TranslatableEnum {
        AUTO,
        ASK,
        MANUAL,
        OFF;

        /** In the settings screen. */
        @Override
        public Component getTranslatedName() {
            return Component.translatable("guidingwind.configuration.journeys." + name().toLowerCase(Locale.ROOT));
        }
    }

    /** Every word of the format. "quest", "quests" and "step" only make sense in a file. */
    static final Set<String> KNOWN = Set.of(
            "mode",
            "target",
            "target_type",
            "dimension",
            "guide",
            "wind",
            "trail",
            "takeover",
            "without_compass",
            "arrival_radius",
            "message",
            "arrival_message",
            "use",
            "quest",
            "quests",
            "step",
            "comment");

    private static final Set<String> TOLD = new HashSet<>();
    /** Longest guide or wind sent to a player, well under what a packet holds. */
    private static final int LONGEST = 16_000;

    public static Journey parse(JsonObject j, String where) {
        for (String k : j.keySet()) if (!KNOWN.contains(k)) once(where, "unknown setting \"" + k + "\", ignored");
        Mode mode = null;
        String m = QuestTarget.text(j, "mode").toUpperCase(Locale.ROOT);
        if (!m.isEmpty())
            try {
                mode = Mode.valueOf(m);
            } catch (IllegalArgumentException e) {
                once(where, "unknown mode \"" + m.toLowerCase(Locale.ROOT) + "\" (auto, ask, manual, off)");
            }
        String trail = QuestTarget.text(j, "trail").toLowerCase(Locale.ROOT);
        if (!trail.isEmpty() && !List.of("wind", "footprints", "dark").contains(trail)) {
            once(where, "unknown trail \"" + trail + "\" (wind, footprints, dark)");
            trail = "";
        }
        String wind = written(j.get("wind"), where, "wind"), guide = written(j.get("guide"), where, "guide");
        if (guide.startsWith("{") && !guideHasSubject(guide)) {
            once(where, "the guide has no \"subject\" (which creature or model), or is not valid JSON: ignored");
            guide = "";
        }
        if (guide.isEmpty() && !wind.isEmpty())
            guide = "wind"; // a wind made for this quest is seen, whoever guides the player usually
        int arrival = j.get("arrival_radius") instanceof JsonPrimitive p && p.isNumber()
                ? Math.max(0, Math.min(256, p.getAsInt()))
                : 0;
        return new Journey(
                mode,
                new JourneyLook(guide, wind, yes(j, "without_compass")),
                trail,
                yes(j, "takeover"),
                arrival,
                QuestTarget.text(j, "message"),
                QuestTarget.text(j, "arrival_message"));
    }

    private static boolean guideHasSubject(String g) {
        try {
            return !QuestTarget.text(JsonParser.parseString(g).getAsJsonObject(), "subject")
                    .isEmpty();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Only the words of a journey, from an object that has others too (a reward, an objective). */
    public static JsonObject only(JsonObject from) {
        JsonObject out = new JsonObject();
        from.entrySet().forEach(e -> {
            if (KNOWN.contains(e.getKey())) out.add(e.getKey(), e.getValue());
        });
        return out;
    }

    /** A name as it is, an object as JSON. */
    private static String written(@Nullable JsonElement e, String where, String what) {
        String s = e == null || e.isJsonNull()
                ? ""
                : e instanceof JsonObject o
                        ? o.isEmpty() ? "" : o.toString()
                        : e.isJsonPrimitive() ? e.getAsString().trim() : "";
        if (s.length() <= LONGEST) return s;
        once(where, "the " + what + " is too long, ignored");
        return "";
    }

    static boolean yes(JsonObject j, String k) {
        return j.get(k) instanceof JsonPrimitive p
                && (p.isBoolean() ? p.getAsBoolean() : p.isNumber() && p.getAsInt() != 0);
    }

    /** The settings of {@code over} on top of those of {@code under}. */
    public static JsonObject merge(@Nullable JsonObject under, @Nullable JsonObject over) {
        JsonObject out = under == null ? new JsonObject() : under.deepCopy();
        if (over != null) over.entrySet().forEach(e -> out.add(e.getKey(), e.getValue()));
        return out;
    }

    /** A text of a quest: a translation key when there is one by that name, else the text itself. */
    public static Component say(String text) {
        return Component.translatableWithFallback(text, text);
    }

    /** Each mistake is said once: quests are read again and again. */
    static void once(String where, String what) {
        if (TOLD.size() < 500 && TOLD.add(where + what)) GuidingWind.LOGGER.warn("Quest journey {}: {}", where, what);
    }

    static void forgetMistakes() {
        TOLD.clear();
    }
}
