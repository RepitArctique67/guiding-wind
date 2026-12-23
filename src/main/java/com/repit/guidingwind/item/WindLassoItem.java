package com.repit.guidingwind.item;

import com.repit.guidingwind.config.ServerConfig;
import com.repit.guidingwind.mixin.DropsAccess;
import com.repit.guidingwind.quest.JourneyEvent;
import com.repit.guidingwind.registry.ModRegistry;
import com.repit.guidingwind.search.TargetCatalog;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.jetbrains.annotations.Nullable;

/**
 * The Wind Lasso: used on a weakened creature (at most 10 % of its health by default), it takes it away in a whirl of
 * wind and leaves a Captured Guide in its place. Used up each time. Never a player, a boss, a creature the server
 * forbids, or someone else's pet.
 */
public class WindLassoItem extends Item {
    /** Parts of the creature's data that only say where it was and what it was doing: not kept in its look. */
    private static final List<String> MOMENT = List.of(
            "Pos",
            "Motion",
            "Rotation",
            "UUID",
            "FallDistance",
            "Fire",
            "Air",
            "OnGround",
            "PortalCooldown",
            "Invulnerable",
            "Health",
            "HurtTime",
            "HurtByTimestamp",
            "DeathTime",
            "AbsorptionAmount",
            "Brain",
            "attributes",
            "active_effects",
            "leash",
            "Passengers",
            "Leash",
            "ArmorItems",
            "HandItems",
            "body_armor_item",
            "ArmorDropChances",
            "HandDropChances",
            "Inventory",
            "Owner",
            "LoveCause",
            "InLove",
            "Items",
            "SaddleItem",
            "Saddle");

    public WindLassoItem(Properties properties) {
        super(properties);
    }

    /** Why this creature cannot be captured by this player, as a message key; null if it can. */
    public static @Nullable String why(Player player, Mob mob) {
        if (!ServerConfig.CAPTURE.get()) return "message.guidingwind.capture.off";
        if (!allowed(mob.getType())) return "message.guidingwind.capture.never";
        if (mob instanceof OwnableEntity pet
                && pet.getOwnerUUID() != null
                && !pet.getOwnerUUID().equals(player.getUUID())) return "message.guidingwind.capture.owned";
        if (mob.getHealth() > mob.getMaxHealth() * ServerConfig.CAPTURE_HEALTH.get())
            return "message.guidingwind.capture.healthy";
        return null;
    }

    /** Not a boss, not forbidden by the server. */
    public static boolean allowed(EntityType<?> type) {
        return !type.is(Tags.EntityTypes.BOSSES)
                && !TargetCatalog.listed(
                        ServerConfig.CAPTURE_BLACKLIST.get(), BuiltInRegistries.ENTITY_TYPE.getKey(type));
    }

    /** Takes the creature: the lasso is used up, the Captured Guide given (or dropped when the inventory is full). */
    public static ItemStack capture(ServerPlayer player, Mob mob, ItemStack lasso) {
        // What the player gave it stays there: saddle, chest and all that is inside, armour, items picked up.
        mob.dropPreservedEquipment();
        ((DropsAccess) mob).guidingwind$dropEquipment();
        CompoundTag look = mob.saveWithoutId(new CompoundTag());
        MOMENT.forEach(look::remove);
        String name = mob.hasCustomName() ? mob.getCustomName().getString() : "";
        ItemStack out = new ItemStack(ModRegistry.CAPTURED_GUIDE.get());
        out.set(
                ModRegistry.CAPTURED.get(),
                new Captured(
                        BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).toString(), name, look, new CompoundTag()));
        ServerLevel level = player.serverLevel();
        level.sendParticles(
                ParticleTypes.GUST, mob.getX(), mob.getY() + mob.getBbHeight() / 2, mob.getZ(), 1, 0, 0, 0, 0);
        level.sendParticles(
                ParticleTypes.CLOUD,
                mob.getX(),
                mob.getY() + mob.getBbHeight() / 2,
                mob.getZ(),
                12,
                mob.getBbWidth() / 2,
                mob.getBbHeight() / 2,
                mob.getBbWidth() / 2,
                0.02);
        level.playSound(
                null, mob.blockPosition(), SoundEvents.WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 0.8f, 1.3f);
        mob.discard();
        NeoForge.EVENT_BUS.post(new JourneyEvent.Captured(
                player, BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).toString()));
        if (!player.getAbilities().instabuild) lasso.shrink(1);
        ItemStack given = out.copy(); // the inventory takes the stack itself
        if (!player.getInventory().add(out)) player.drop(out, false);
        return given;
    }

    /** Before the creature itself answers the click (a villager would trade, a wolf sit). */
    public static void onInteract(PlayerInteractEvent.EntityInteract event) {
        ItemStack stack = event.getItemStack();
        if (!stack.is(ModRegistry.WIND_LASSO.get()) || !(event.getTarget() instanceof Mob mob)) return;
        event.setCanceled(true);
        String why = why(event.getEntity(), mob);
        event.setCancellationResult(
                why == null ? InteractionResult.sidedSuccess(event.getLevel().isClientSide) : InteractionResult.FAIL);
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (why != null)
            player.displayClientMessage(
                    Component.translatable(why, Math.round(ServerConfig.CAPTURE_HEALTH.get() * 100)), true);
        else
            player.displayClientMessage(
                    Component.translatable(
                            "message.guidingwind.capture.done",
                            capture(player, mob, stack).getHoverName()),
                    true);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable(
                        "tooltip.guidingwind.wind_lasso", Math.round(ServerConfig.CAPTURE_HEALTH.getDefault() * 100))
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.guidingwind.wind_lasso_usage")
                .withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC));
    }
}
