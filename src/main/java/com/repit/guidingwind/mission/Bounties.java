package com.repit.guidingwind.mission;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import com.repit.guidingwind.guide.GuidingWindApi;
import java.util.*;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SpawnEggItem;
import org.jetbrains.annotations.Nullable;

/** The bounties of the mod Bountiful that the player carries, read without needing that mod. */
final class Bounties {
    private static final ResourceLocation BOUNTY_ITEM = ResourceLocation.fromNamespaceAndPath("bountiful", "bounty");

    /**
     * Bountiful: every bounty item in the inventory. Its objectives are read through the component's
     * own codec as JSON (no dependency on Bountiful's classes): {content, logicName, amount}.
     */
    static void bountiful(ServerPlayer player, List<Missions.Mission> out) {
        Item bountyItem = BuiltInRegistries.ITEM.getOptional(BOUNTY_ITEM).orElse(null);
        DataComponentType<?> objType = BuiltInRegistries.DATA_COMPONENT_TYPE.get(Missions.BOUNTY_OBJECTIVES);
        if (bountyItem == null || objType == null || objType.codec() == null) return;
        Component source = Component.translatable("screen.guidingwind.mission.source.bountiful");
        var inv = player.getInventory();
        for (int slot = 0; slot < inv.getContainerSize(); slot++) {
            ItemStack stack = inv.getItem(slot);
            if (!stack.is(bountyItem)) continue;
            JsonElement json = encode(
                    player.registryAccess().createSerializationContext(JsonOps.INSTANCE), objType, stack.get(objType));
            if (json == null || !json.isJsonArray()) continue;
            int idx = 0;
            for (JsonElement el : json.getAsJsonArray()) {
                if (!el.isJsonObject()) continue;
                JsonObject objective = el.getAsJsonObject();
                String content = str(objective, "content", "");
                String logic = str(objective, "logicName", "item");
                logic = logic.substring(logic.indexOf(':') + 1);
                int amount = objective.has("amount") && objective.get("amount").isJsonPrimitive()
                        ? objective.get("amount").getAsInt()
                        : 0;
                String key = "bountiful:" + slot + ":" + idx++ + ":" + content;
                Missions.Mission m = bountyObjective(player, key, logic, content, amount, source);
                if (m != null) out.add(m);
            }
        }
    }

    private static @Nullable Missions.Mission bountyObjective(
            ServerPlayer player, String key, String logic, String content, int amount, Component source) {
        ServerLevel level = player.serverLevel();
        String count = amount > 0 ? amount + " × " : "";
        List<MissionRoutes.Route> routes = new ArrayList<>();
        Component title;
        ItemStack icon;
        if (logic.equals("entity")) {
            ResourceLocation id = ResourceLocation.tryParse(content);
            EntityType<?> type = id == null
                    ? null
                    : BuiltInRegistries.ENTITY_TYPE.getOptional(id).orElse(null);
            if (type == null) return null;
            title = Component.translatable("screen.guidingwind.mission.kill", count, type.getDescription());
            SpawnEggItem egg = SpawnEggItem.byId(type);
            icon = egg != null ? new ItemStack(egg) : new ItemStack(Items.IRON_SWORD);
            MissionRoutes.mobRoutes(player, level, type, type.getDescription(), routes, GuidingWindApi.Source.MISSION);
        } else if (logic.equals("item") || logic.equals("item_tag")) {
            List<Item> items = new ArrayList<>();
            if (content.startsWith("#")) {
                ResourceLocation tag = ResourceLocation.tryParse(content.substring(1));
                if (tag != null)
                    BuiltInRegistries.ITEM
                            .getTagOrEmpty(TagKey.create(Registries.ITEM, tag))
                            .forEach(h -> items.add(h.value()));
            } else {
                ResourceLocation id = ResourceLocation.tryParse(content);
                if (id != null) BuiltInRegistries.ITEM.getOptional(id).ifPresent(items::add);
            }
            if (items.isEmpty()) return null;
            Item main = items.get(0);
            Component itemName = content.startsWith("#") ? Component.literal(content) : main.getDescription();
            title = Component.translatable("screen.guidingwind.mission.fetch", count, itemName);
            icon = new ItemStack(main);
            MissionRoutes.itemRoutes(player, level, items, routes);
        } else {
            return null; // advancement criteria, commands: nothing to find in the world
        }
        MissionRoutes.boardRoute(player, routes);
        return new Missions.Mission(key, title, icon, source, routes);
    }

    @SuppressWarnings("unchecked")
    private static <T> @Nullable JsonElement encode(
            DynamicOps<JsonElement> ops, DataComponentType<T> type, @Nullable Object value) {
        if (value == null) return null;
        return type.codec().encodeStart(ops, (T) value).result().orElse(null);
    }

    private static String str(JsonObject o, String k, String def) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : def;
    }

    private Bounties() {}
}
