package com.repit.guidingwind.compat.ftbquests;

import com.repit.guidingwind.guide.GuidingWindApi;
import com.repit.guidingwind.guide.Tiers;
import com.repit.guidingwind.quest.QuestTarget;
import com.repit.guidingwind.quest.Quests;
import dev.ftb.mods.ftblibrary.config.ConfigGroup;
import dev.ftb.mods.ftblibrary.config.NameMap;
import dev.ftb.mods.ftbquests.quest.Quest;
import dev.ftb.mods.ftbquests.quest.reward.Reward;
import dev.ftb.mods.ftbquests.quest.reward.RewardType;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/** The rewards: a journey that begins, a guide to keep, a chapter of the book that opens. */
final class WindRewards {
    static RewardType journeyType, guideType, unlockType;

    static final class JourneyReward extends Reward {
        final JourneyFields journey = new JourneyFields();

        JourneyReward(long id, Quest quest) {
            super(id, quest);
        }

        @Override
        public RewardType getType() {
            return journeyType;
        }

        @Override
        public void writeData(CompoundTag nbt, HolderLookup.Provider provider) {
            super.writeData(nbt, provider);
            journey.write(nbt);
        }

        @Override
        public void readData(CompoundTag nbt, HolderLookup.Provider provider) {
            super.readData(nbt, provider);
            journey.read(nbt);
        }

        @Override
        public void writeNetData(RegistryFriendlyByteBuf buffer) {
            super.writeNetData(buffer);
            journey.write(buffer);
        }

        @Override
        public void readNetData(RegistryFriendlyByteBuf buffer) {
            super.readNetData(buffer);
            journey.read(buffer);
        }

        @Override
        public void fillConfigGroup(ConfigGroup config) {
            super.fillConfigGroup(config);
            journey.edit(config);
        }

        @Override
        public Component getAltTitle() {
            QuestTarget target = QuestTarget.written(journey.json(), null);
            return target == null
                    ? Component.translatable("guidingwind.ftb.title.journey")
                    : Component.translatable("guidingwind.ftb.title.journey_to", target.describe());
        }

        @Override
        public boolean claim(ServerPlayer player, boolean notify) {
            Quests.reward(player, journey.json(), "ftbquests:" + getCodeString().toLowerCase(Locale.ROOT));
            return true;
        }
    }

    static final class GiveGuideReward extends Reward {
        private String guide = "minecraft:fox";

        GiveGuideReward(long id, Quest quest) {
            super(id, quest);
        }

        @Override
        public RewardType getType() {
            return guideType;
        }

        @Override
        public void writeData(CompoundTag nbt, HolderLookup.Provider provider) {
            super.writeData(nbt, provider);
            nbt.putString("guide", guide);
        }

        @Override
        public void readData(CompoundTag nbt, HolderLookup.Provider provider) {
            super.readData(nbt, provider);
            guide = nbt.getString("guide");
        }

        @Override
        public void writeNetData(RegistryFriendlyByteBuf buffer) {
            super.writeNetData(buffer);
            buffer.writeUtf(guide);
        }

        @Override
        public void readNetData(RegistryFriendlyByteBuf buffer) {
            super.readNetData(buffer);
            guide = buffer.readUtf();
        }

        @Override
        public void fillConfigGroup(ConfigGroup config) {
            super.fillConfigGroup(config);
            config.addString("guide", guide, v -> guide = v.trim(), "minecraft:fox")
                    .setNameKey("guidingwind.ftb.guide_given");
        }

        @Override
        public Component getAltTitle() {
            return Component.translatable("guidingwind.ftb.title.guide", new QuestTarget.Creature(guide).describe());
        }

        @Override
        public boolean claim(ServerPlayer player, boolean notify) {
            GuidingWindApi.giveGuide(player, guide);
            return true;
        }
    }

    static final class UnlockReward extends Reward {
        private Tiers.Chapter chapter = Tiers.Chapter.values()[0];
        private int tier = 2;

        UnlockReward(long id, Quest quest) {
            super(id, quest);
        }

        @Override
        public RewardType getType() {
            return unlockType;
        }

        private void chapter(String key) {
            var c = Tiers.Chapter.byKey(key);
            if (c != null) chapter = c;
        }

        @Override
        public void writeData(CompoundTag nbt, HolderLookup.Provider provider) {
            super.writeData(nbt, provider);
            nbt.putString("chapter", chapter.key());
            nbt.putInt("tier", tier);
        }

        @Override
        public void readData(CompoundTag nbt, HolderLookup.Provider provider) {
            super.readData(nbt, provider);
            chapter(nbt.getString("chapter"));
            tier = Math.max(1, Math.min(Tiers.MAX, nbt.getInt("tier")));
        }

        @Override
        public void writeNetData(RegistryFriendlyByteBuf buffer) {
            super.writeNetData(buffer);
            buffer.writeUtf(chapter.key());
            buffer.writeVarInt(tier);
        }

        @Override
        public void readNetData(RegistryFriendlyByteBuf buffer) {
            super.readNetData(buffer);
            chapter(buffer.readUtf());
            tier = buffer.readVarInt();
        }

        @Override
        public void fillConfigGroup(ConfigGroup config) {
            super.fillConfigGroup(config);
            List<String> keys = Arrays.stream(Tiers.Chapter.values())
                    .map(Tiers.Chapter::key)
                    .toList();
            config.addEnum(
                            "chapter",
                            chapter.key(),
                            this::chapter,
                            NameMap.of(keys.get(0), keys)
                                    .name(k -> Component.translatable("screen.guidingwind.tab." + k))
                                    .create())
                    .setNameKey("guidingwind.ftb.chapter");
            config.addInt("tier", tier, v -> tier = v, 2, 1, Tiers.MAX).setNameKey("guidingwind.ftb.tier");
        }

        @Override
        public Component getAltTitle() {
            return Component.translatable(
                    "guidingwind.ftb.title.unlock",
                    Component.translatable("screen.guidingwind.tab." + chapter.key()),
                    tier);
        }

        @Override
        public boolean claim(ServerPlayer player, boolean notify) {
            Tiers.unlock(player, chapter, tier);
            return true;
        }
    }

    private WindRewards() {}
}
