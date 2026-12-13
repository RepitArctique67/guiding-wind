package com.repit.guidingwind.item;

import com.repit.guidingwind.config.CommonConfig;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import net.neoforged.neoforge.common.conditions.ICondition;

/**
 * Recipe condition {@code {"type": "guidingwind:upgrade_enabled", "feature": "nether"}}: the upgrade
 * recipe exists only if its feature is enabled and upgrades are required (otherwise every compass has it).
 */
public record UpgradeEnabledCondition(String feature) implements ICondition {
    public static final MapCodec<UpgradeEnabledCondition> CODEC =
            Codec.STRING.fieldOf("feature").xmap(UpgradeEnabledCondition::new, UpgradeEnabledCondition::feature);

    @Override
    public boolean test(IContext context) {
        if (!CommonConfig.REQUIRE_UPGRADES.get()) return false;
        try {
            return CompassFeature.valueOf(feature.toUpperCase(java.util.Locale.ROOT)).enabled();
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    @Override
    public MapCodec<? extends ICondition> codec() {
        return CODEC;
    }
}
