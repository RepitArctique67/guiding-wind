package com.repit.guidingwind.item;

import com.repit.guidingwind.client.ClientHooks;
import com.repit.guidingwind.registry.ModRegistry;
import java.util.List;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.neoforged.fml.loading.FMLEnvironment;

/**
 * Right-click: opens the book. Left-click (or G): a gust of wind when a guide is active.
 */
public class GuidingCompassItem extends Item {

    public GuidingCompassItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        // Right-click always opens the book (the gust is a left-click, see GuidingWindClient).
        if (level.isClientSide && FMLEnvironment.dist.isClient()) {
            ClientHooks.useCompass(true);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    public boolean isFoil(ItemStack stack) {
        return false; // the rune art speaks for itself
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        CompassData data = stack.getOrDefault(ModRegistry.COMPASS_DATA.get(), CompassData.EMPTY);
        data.target()
                .ifPresentOrElse(
                        t -> tooltip.add(Component.translatable("tooltip.guidingwind.target", t.displayName())
                                .withStyle(ChatFormatting.AQUA)),
                        () -> tooltip.add(Component.translatable("tooltip.guidingwind.no_target")
                                .withStyle(ChatFormatting.GRAY)));
        tooltip.add(Component.translatable(
                        "tooltip.guidingwind.state." + data.state().name().toLowerCase(Locale.ROOT))
                .withStyle(ChatFormatting.DARK_GRAY));
        for (CompassFeature feature : CompassFeature.values())
            if (CompassFeature.has(stack, feature))
                tooltip.add(Component.translatable(
                                "tooltip.guidingwind.feature." + feature.name().toLowerCase(Locale.ROOT))
                        .withStyle(ChatFormatting.GOLD));
        tooltip.add(Component.translatable(
                        FMLEnvironment.dist.isClient() && ClientHooks.creatureLeads()
                                ? "tooltip.guidingwind.usage_guide"
                                : "tooltip.guidingwind.usage")
                .withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC));
    }
}
