package com.repit.guidingwind.item;

import com.repit.guidingwind.guide.Guides;
import com.repit.guidingwind.registry.ModRegistry;
import java.util.List;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

/** A captured creature, as a note: it can be traded like any item; used, it joins the player's guides and is gone. */
public class CapturedGuideItem extends Item {
    public CapturedGuideItem(Properties properties) {
        super(properties);
    }

    /** The creature's own name, else the name of its kind. */
    public static Component creature(ItemStack stack) {
        Captured captured = stack.get(ModRegistry.CAPTURED.get());
        if (captured == null) return Component.translatable("item.guidingwind.captured_guide.nobody");
        if (!captured.name().isEmpty()) return Component.literal(captured.name());
        ResourceLocation id = ResourceLocation.tryParse(captured.entity());
        return id == null
                ? Component.literal(captured.entity())
                : BuiltInRegistries.ENTITY_TYPE
                        .getOptional(id)
                        .map(t -> t.getDescription())
                        .orElse(Component.literal(captured.entity()));
    }

    /** The tooltip shows the creature itself, small, as it looked. */
    public record Picture(Captured captured) implements TooltipComponent {}

    @Override
    public Optional<TooltipComponent> getTooltipImage(ItemStack stack) {
        Captured c = stack.get(ModRegistry.CAPTURED.get());
        return c == null ? Optional.empty() : Optional.of(new Picture(c));
    }

    @Override
    public Component getName(ItemStack stack) {
        return Component.translatable("item.guidingwind.captured_guide.of", creature(stack));
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        Captured captured = stack.get(ModRegistry.CAPTURED.get());
        if (captured == null) return InteractionResultHolder.fail(stack);
        if (player instanceof ServerPlayer sp) {
            if (captured.poster().isEmpty()) Guides.give(sp, captured.entity(), captured.name(), captured.look());
            else Guides.add(sp, captured.poster()); // packaged from a book: as it was, name, story and settings
            sp.displayClientMessage(Component.translatable("message.guidingwind.capture.added", creature(stack)), true);
            level.playSound(null, sp.blockPosition(), SoundEvents.BOOK_PAGE_TURN, SoundSource.PLAYERS, 1f, 1f);
            stack.shrink(1);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        Captured c = stack.get(ModRegistry.CAPTURED.get());
        if (c != null && c.poster().contains("lore"))
            tooltip.add(Component.literal(c.poster().getString("lore"))
                    .withStyle(ChatFormatting.ITALIC, ChatFormatting.DARK_PURPLE));
        if (c != null) tooltip.add(Component.literal(c.entity()).withStyle(ChatFormatting.DARK_GRAY));
        tooltip.add(Component.translatable("tooltip.guidingwind.captured_guide").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.guidingwind.captured_guide_trade")
                .withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC));
    }
}
