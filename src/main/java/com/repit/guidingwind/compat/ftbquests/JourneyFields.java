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
        JsonObject json = new JsonObject();
        texts.forEach((k, v) -> {
            if (!v.isBlank()) json.addProperty(k, v);
        });
        yes.forEach((k, v) -> {
            if (v) json.addProperty(k, true);
        });
        if (arrival > 0) json.addProperty("arrival_radius", arrival);
        return json;
    }

    void write(CompoundTag nbt) {
        CompoundTag tag = new CompoundTag();
        texts.forEach((k, v) -> {
            if (!v.isBlank()) tag.putString(k, v);
        });
        yes.forEach((k, v) -> {
            if (v) tag.putBoolean(k, true);
        });
        if (arrival > 0) tag.putInt("arrival_radius", arrival);
        if (!tag.isEmpty()) nbt.put(KEY, tag);
    }

    void read(CompoundTag nbt) {
        CompoundTag tag = nbt.getCompound(KEY);
        for (String k : TEXTS) texts.put(k, tag.getString(k));
        for (String k : YES) yes.put(k, tag.getBoolean(k));
        arrival = tag.getInt("arrival_radius");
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

    void edit(ConfigGroup group) {
        order = 0;
        line(group, "target");
        pick(group, "target_type", TYPES);
        pick(group, "mode", MODES);
        line(group, "guide");
        line(group, "wind");
        pick(group, "trail", TRAILS);
        for (String k : YES)
            group.addBool(k, yes.getOrDefault(k, false), v -> yes.put(k, v), false)
                    .setNameKey(NAME + k)
                    .setOrder(++order);
        group.addInt("arrival_radius", arrival, v -> arrival = v, 0, 0, 256)
                .setNameKey(NAME + "arrival_radius")
                .setOrder(++order);
        line(group, "message");
        line(group, "arrival_message");
        line(group, "dimension");
        line(group, "use");
    }

    /** FTB Quests sorts its settings by name, unless told otherwise. */
    private int order;

    private void line(ConfigGroup c, String k) {
        c.addString(k, text(k), v -> set(k, v), "").setNameKey(NAME + k).setOrder(++order);
    }

    private void pick(ConfigGroup c, String key, List<String> choices) {
        c.addEnum(
                        key,
                        choices.contains(text(key)) ? text(key) : "",
                        v -> set(key, v),
                        NameMap.of("", choices)
                                .name(v -> Component.translatable(NAME + key + "." + (v.isEmpty() ? "default" : v)))
                                .create())
                .setNameKey(NAME + key)
                .setOrder(++order);
    }
}
