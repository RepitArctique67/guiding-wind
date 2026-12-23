package com.repit.guidingwind.quest;

import com.google.gson.JsonObject;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

/** A quest mod, as seen from here. Everything else (searching, starting, looks, the book) is the same for all of them. */
public interface QuestSource {
    /** The name the book shows. */
    Component name();

    /** The quests this player can work on now, with their unfinished objectives. */
    List<Active> active(ServerPlayer player);

    /** The player reached the end of a journey: objectives of this mod that wait for it are done. */
    void arrived(ServerPlayer player, JourneyEvent.Arrived journey);

    /** The player captured a creature. */
    void captured(ServerPlayer player, String creature);

    /**
     * @param id       the quest, written the same way as in files: "questlog:find_village", "ftbquests:1a2b3c4d5e6f7081"
     * @param followed journeys may begin by themselves without the quest asking (the player works on it now)
     * @param settings what the quest itself says of its journeys, or null
     */
    record Active(
            ResourceLocation id, Component title, boolean followed, @Nullable JsonObject settings, List<Step> steps) {}

    /** @param data the objective as its mod writes it; {@code settings}: what it says of its own journey, or null */
    record Step(String key, JsonObject data, @Nullable JsonObject settings) {}
}
