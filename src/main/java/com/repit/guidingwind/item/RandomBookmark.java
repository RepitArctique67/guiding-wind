package com.repit.guidingwind.item;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.repit.guidingwind.registry.ModRegistry;
import java.util.List;
import java.util.Objects;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.functions.LootItemConditionalFunction;
import net.minecraft.world.level.storage.loot.functions.LootItemFunctionType;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;

/**
 * Loot function {@code {"function": "guidingwind:random_bookmark", "chapters": ["groups", "caves"]}}: writes one of these
 * chapters on the bookmark, among those that can be used here; nothing is found if none can.
 */
public class RandomBookmark extends LootItemConditionalFunction {
    public static final MapCodec<RandomBookmark> CODEC = RecordCodecBuilder.mapCodec(i -> commonFields(i)
            .and(Codec.STRING.listOf().fieldOf("chapters").forGetter(f -> f.chapters))
            .apply(i, RandomBookmark::new));
    private final List<String> chapters;

    private RandomBookmark(List<LootItemCondition> conditions, List<String> chapters) {
        super(conditions);
        this.chapters = chapters;
    }

    @Override
    public LootItemFunctionType<RandomBookmark> getType() {
        return ModRegistry.RANDOM_BOOKMARK.get();
    }

    @Override
    protected ItemStack run(ItemStack stack, LootContext context) {
        List<CompassFeature> can = chapters.stream()
                .map(CompassFeature::byName)
                .filter(Objects::nonNull)
                .filter(CompassFeature::offered)
                .toList();
        return can.isEmpty()
                ? ItemStack.EMPTY
                : BookmarkItem.of(can.get(context.getRandom().nextInt(can.size())));
    }
}
