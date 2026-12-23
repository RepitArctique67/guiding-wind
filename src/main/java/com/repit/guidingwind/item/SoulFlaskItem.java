package com.repit.guidingwind.item;

import com.repit.guidingwind.registry.ModRegistry;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

/** Soul flask (M6): filled by kills made with the ritual knife, spent by the book to divine a player. */
public class SoulFlaskItem extends Item {
    public SoulFlaskItem(Properties properties) {
        super(properties);
    }

    @Override
    public boolean isFoil(ItemStack stack) {
        return stack.getOrDefault(ModRegistry.SOUL.get(), 0) > 0;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.guidingwind.soul", stack.getOrDefault(ModRegistry.SOUL.get(), 0))
                .withStyle(ChatFormatting.DARK_AQUA));
        tooltip.add(Component.translatable("tooltip.guidingwind.soul_usage")
                .withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC));
    }
}
