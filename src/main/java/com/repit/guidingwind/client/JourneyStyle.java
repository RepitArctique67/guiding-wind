package com.repit.guidingwind.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.client.wind.WindDef;
import com.repit.guidingwind.client.wind.WindPacks;
import com.repit.guidingwind.network.LeadUndergroundPayload;
import com.repit.guidingwind.network.QuestChoicePayload;
import com.repit.guidingwind.quest.JourneyLook;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/** The look a quest gives to the journey going on: its guide and its wind, instead of the player's choices. */
public final class JourneyStyle {
    private static JourneyLook look = JourneyLook.NONE;
    private static @Nullable WindDef wind;

    /** The look of the journey that begins (the player may have asked to keep their own guide and wind). */
    static void set(JourneyLook asked) {
        look = asked == null || asked.equals(JourneyLook.NONE)
                ? JourneyLook.NONE
                : ClientConfig.QUEST_LOOKS.get() ? asked : new JourneyLook("", "", asked.withoutBook());
        GuideDef.imposed = look.who().isBlank() ? null : look.who().trim();
        wind = wind(look.wind().trim());
    }

    static JourneyLook now() {
        return look;
    }

    static void clear() {
        set(JourneyLook.NONE);
    }

    static boolean withoutBook() {
        return look.withoutBook();
    }

    /** With a creature that leads: the wind shows too, as the player asked, or as the quest did by choosing one. */
    public static boolean windToo() {
        return ClientConfig.GUIDE_WIND.get() || wind != null;
    }

    /** The wind the quest chose, or null. */
    public static @Nullable WindDef wind() {
        return wind;
    }

    // ------------------------------------------------------------------ reading what was sent

    private static @Nullable WindDef wind(String text) {
        if (text.isEmpty()) return null;
        try {
            if (text.startsWith("{"))
                return WindPacks.forQuest(WindDef.parse(
                        GuidingWind.id("quest"), JsonParser.parseString(text).getAsJsonObject()));
            WindDef pack = text.contains(":") ? WindPacks.all().get(ResourceLocation.parse(text)) : null;
            if (pack != null && pack.guide() == null) return WindPacks.forQuest(pack);
            String style = text.startsWith("guidingwind:") ? text.substring("guidingwind:".length()) : text;
            if (WindPacks.known(style)) return WindPacks.forQuest(WindPacks.packOf(style));
            GuidingWind.LOGGER.warn("A quest asks for the wind \"{}\", which is not here: the usual one is used", text);
        } catch (RuntimeException e) {
            GuidingWind.LOGGER.warn(
                    "A quest asks for a wind that cannot be read: the usual one is used ({})", e.toString());
        }
        return null;
    }

    private static String readFrom = "";
    private static JsonObject read = new JsonObject();

    /** A guide written whole, as JSON. */
    static @Nullable JsonObject written(String choice) {
        if (!choice.startsWith("{")) return null;
        if (!choice.equals(readFrom)) {
            readFrom = choice;
            try {
                read = JsonParser.parseString(choice).getAsJsonObject();
            } catch (RuntimeException e) {
                read = new JsonObject();
                GuidingWind.LOGGER.warn("A quest asks for a guide that cannot be read ({})", e.toString());
            }
        }
        return read;
    }

    static String text(JsonObject j, String k) {
        return j.get(k) instanceof JsonPrimitive p ? p.getAsString() : "";
    }

    /** What the creature wears, its colour, its age: "nbt", written as in a /summon command. */
    static CompoundTag nbt(String choice) {
        JsonObject json = written(choice);
        String s = json == null ? "" : text(json, "nbt");
        if (!s.isBlank())
            try {
                return TagParser.parseTag(s);
            } catch (CommandSyntaxException e) {
                GuidingWind.LOGGER.warn("A quest's guide has an \"nbt\" that cannot be read: {}", e.getMessage());
            }
        return new CompoundTag();
    }

    // ------------------------------------------------------------------ what the player accepts

    private static String told = "";

    /** Tells the server, at the beginning and each time an option changes. */
    static void tell(LocalPlayer player) {
        if (player.tickCount % 20 != 0) return;
        String now = ClientConfig.QUEST_JOURNEYS.get() + "|" + ClientConfig.QUEST_TAKEOVER.get() + "|"
                + ClientConfig.LEAD_UNDERGROUND.get();
        if (now.equals(told)) return;
        told = now;
        PacketDistributor.sendToServer(
                new QuestChoicePayload(ClientConfig.QUEST_JOURNEYS.get(), ClientConfig.QUEST_TAKEOVER.get()));
        if (player.connection.hasChannel(LeadUndergroundPayload.TYPE))
            PacketDistributor.sendToServer(new LeadUndergroundPayload(ClientConfig.LEAD_UNDERGROUND.get()));
    }

    /** Another server does not know yet. */
    static void left() {
        clear();
        told = "";
    }

    private JourneyStyle() {}
}
