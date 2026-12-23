package com.repit.guidingwind.item;

import com.repit.guidingwind.registry.ModRegistry;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

/**
 * A bookmark: the chapter written on it (component "chapter") joins the book for good. Used with the compass in the other hand,
 * or slipped into its empty slot in the open book. Recipes and loot are data: a pack can change how each one is found.
 */
public class BookmarkItem extends Item {
    public BookmarkItem(Properties properties) {
        super(properties);
    }

    /** Null: nothing (known) is written on it. */
    public static CompassFeature chapter(ItemStack stack) {
        return stack.getItem() instanceof BookmarkItem
                ? CompassFeature.byName(stack.getOrDefault(ModRegistry.CHAPTER.get(), ""))
                : null;
    }

    public static ItemStack of(CompassFeature feature) {
        ItemStack s = new ItemStack(ModRegistry.BOOKMARK.get());
        s.set(ModRegistry.CHAPTER.get(), feature.id());
        return s;
    }

    /** Slips the bookmark into the compass; false if it already has it. */
    public static boolean insert(Player player, ItemStack bookmark, ItemStack compass) {
        CompassFeature feature = chapter(bookmark);
        if (feature == null
                || !(compass.getItem() instanceof GuidingCompassItem)
                || CompassFeature.has(compass, feature)) return false;
        CompassFeature.add(compass, feature);
        bookmark.consume(1, player);
        player.level()
                .playSound(null, player.blockPosition(), SoundEvents.BOOK_PAGE_TURN, SoundSource.PLAYERS, 1, 0.8f);
        player.displayClientMessage(Component.translatable("message.guidingwind.bookmark_added", name(feature)), true);
        return true;
    }

    /** From the open book: the bookmark anywhere in the inventory, the compass in a hand. */
    public static boolean insertFromBook(ServerPlayer player, String chapter) {
        ItemStack compass = player.getMainHandItem().getItem() instanceof GuidingCompassItem
                ? player.getMainHandItem()
                : player.getOffhandItem();
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack s = player.getInventory().getItem(i);
            CompassFeature f = chapter(s);
            if (f != null && f.id().equals(chapter)) return insert(player, s, compass);
        }
        return false;
    }

    public static Component name(CompassFeature f) {
        return Component.translatable("screen.guidingwind.tab." + f.chapter());
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand),
                other =
                        player.getItemInHand(
                                hand == InteractionHand.MAIN_HAND
                                        ? InteractionHand.OFF_HAND
                                        : InteractionHand.MAIN_HAND);
        if (chapter(stack) == null) return InteractionResultHolder.pass(stack);
        if (level.isClientSide) return InteractionResultHolder.success(stack);
        if (!(other.getItem() instanceof GuidingCompassItem))
            player.displayClientMessage(Component.translatable("message.guidingwind.bookmark_how"), true);
        else if (!insert(player, stack, other))
            player.displayClientMessage(
                    Component.translatable("message.guidingwind.bookmark_already", name(chapter(stack))), true);
        return InteractionResultHolder.consume(stack);
    }

    @Override
    public Component getName(ItemStack stack) {
        CompassFeature f = chapter(stack);
        return f == null ? super.getName(stack) : Component.translatable("item.guidingwind.bookmark.of", name(f));
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        CompassFeature feature = chapter(stack);
        if (feature != null)
            tooltip.add(Component.translatable("tooltip.guidingwind.feature." + feature.id())
                    .withStyle(ChatFormatting.GOLD));
        tooltip.add(Component.translatable("tooltip.guidingwind.bookmark")
                .withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC));
    }
}
