package com.repit.guidingwind.item;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import net.neoforged.neoforge.common.conditions.ICondition;

/**
 * Recipe condition {@code {"type": "guidingwind:upgrade_enabled", "feature": "nether"}}: the recipe of
 * a bookmark exists only if its chapter can be used here and bookmarks are wanted (otherwise every compass has it).
 */
public record UpgradeEnabledCondition(String feature) implements ICondition {
    public static final MapCodec<UpgradeEnabledCondition> CODEC =
            Codec.STRING.fieldOf("feature").xmap(UpgradeEnabledCondition::new, UpgradeEnabledCondition::feature);

    @Override
    public boolean test(IContext context) {
        CompassFeature f = CompassFeature.byName(feature);
        return f != null && f.offered();
    }

    @Override
    public MapCodec<? extends ICondition> codec() {
        return CODEC;
    }
}
