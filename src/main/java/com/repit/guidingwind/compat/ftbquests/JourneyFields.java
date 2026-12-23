package com.repit.guidingwind.compat.ftbquests;

import com.google.gson.JsonObject;
import com.repit.guidingwind.quest.QuestTarget;
import dev.ftb.mods.ftblibrary.config.ConfigGroup;
import dev.ftb.mods.ftblibrary.config.NameMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;

/** The settings of a journey as FTB Quests edits, saves and sends them: every one is optional. */
final class JourneyFields {
    private static final String KEY = "journey", NAME = "guidingwind.ftb.";
    private static final List<String> MODES = List.of("", "auto", "ask", "manual", "off"),
            TRAILS = List.of("", "wind", "footprints", "dark");
    private static final List<String> TYPES =
            Stream.concat(Stream.of(""), QuestTarget.TYPES.stream()).toList();
    private static final List<String>
            TEXTS =
                    List.of(
                            "target",
                            "target_type",
                            "dimension",
                            "mode",
                            "guide",
                            "wind",
                            "trail",
                            "message",
                            "arrival_message",
                            "use"),
            YES = List.of("takeover", "without_compass");

    private final Map<String, String> texts = new LinkedHashMap<>();
    private final Map<String, Boolean> yes = new LinkedHashMap<>();
    private int arrival;

    String text(String k) {
        return texts.getOrDefault(k, "");
    }

    void set(String k, String v) {
        texts.put(k, v == null ? "" : v.trim());
    }

    /** What was filled in, written as everywhere else. */
    JsonObject json() {
        JsonObject j = new JsonObject();
        texts.forEach((k, v) -> {
            if (!v.isBlank()) j.addProperty(k, v);
        });
        yes.forEach((k, v) -> {
            if (v) j.addProperty(k, true);
        });
        if (arrival > 0) j.addProperty("arrival_radius", arrival);
        return j;
    }

    void write(CompoundTag nbt) {
        CompoundTag t = new CompoundTag();
        texts.forEach((k, v) -> {
            if (!v.isBlank()) t.putString(k, v);
        });
        yes.forEach((k, v) -> {
            if (v) t.putBoolean(k, true);
        });
        if (arrival > 0) t.putInt("arrival_radius", arrival);
        if (!t.isEmpty()) nbt.put(KEY, t);
    }

    void read(CompoundTag nbt) {
        CompoundTag t = nbt.getCompound(KEY);
        for (String k : TEXTS) texts.put(k, t.getString(k));
        for (String k : YES) yes.put(k, t.getBoolean(k));
        arrival = t.getInt("arrival_radius");
    }

    void write(RegistryFriendlyByteBuf buffer) {
        CompoundTag t = new CompoundTag();
        write(t);
        buffer.writeNbt(t);
    }

    void read(RegistryFriendlyByteBuf buffer) {
        CompoundTag t = buffer.readNbt();
        read(t == null ? new CompoundTag() : t);
    }

    // ------------------------------------------------------------------ the editor (client)

    void edit(ConfigGroup c) {
        order = 0;
        line(c, "target");
        pick(c, "target_type", TYPES);
        pick(c, "mode", MODES);
        line(c, "guide");
        line(c, "wind");
        pick(c, "trail", TRAILS);
        for (String k : YES)
            c.addBool(k, yes.getOrDefault(k, false), v -> yes.put(k, v), false)
                    .setNameKey(NAME + k)
                    .setOrder(++order);
        c.addInt("arrival_radius", arrival, v -> arrival = v, 0, 0, 256)
                .setNameKey(NAME + "arrival_radius")
                .setOrder(++order);
        line(c, "message");
        line(c, "arrival_message");
        line(c, "dimension");
        line(c, "use");
    }

    /** FTB Quests sorts its settings by name, unless told otherwise. */
    private int order;

    private void line(ConfigGroup c, String k) {
        c.addString(k, text(k), v -> set(k, v), "").setNameKey(NAME + k).setOrder(++order);
    }

    private void pick(ConfigGroup c, String k, List<String> choices) {
        c.addEnum(
                        k,
                        choices.contains(text(k)) ? text(k) : "",
                        v -> set(k, v),
                        NameMap.of("", choices)
                                .name(v -> Component.translatable(NAME + k + "." + (v.isEmpty() ? "default" : v)))
                                .create())
                .setNameKey(NAME + k)
                .setOrder(++order);
    }
}
