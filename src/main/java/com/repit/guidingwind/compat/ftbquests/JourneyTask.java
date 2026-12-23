package com.repit.guidingwind.compat.ftbquests;

import com.repit.guidingwind.quest.QuestTarget;
import dev.ftb.mods.ftblibrary.config.ConfigGroup;
import dev.ftb.mods.ftbquests.quest.Quest;
import dev.ftb.mods.ftbquests.quest.TeamData;
import dev.ftb.mods.ftbquests.quest.task.AbstractBooleanTask;
import dev.ftb.mods.ftbquests.quest.task.TaskType;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/** Follow the wind to the end. */
public final class JourneyTask extends AbstractBooleanTask {
    static TaskType type;
    final JourneyFields journey = new JourneyFields();
    private boolean there;

    public JourneyTask(long id, Quest quest) {
        super(id, quest);
    }

    @Override
    public TaskType getType() {
        return type;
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
    public MutableComponent getAltTitle() {
        QuestTarget target = QuestTarget.written(journey.json(), null);
        return target == null
                ? Component.translatable("guidingwind.ftb.title.journey")
                : Component.translatable("guidingwind.ftb.title.journey_to", target.describe());
    }

    /** Only the end of the journey completes it, never a click. */
    @Override
    public boolean canSubmit(TeamData teamData, ServerPlayer player) {
        return there;
    }

    void arrived(TeamData data, ServerPlayer player) {
        there = true;
        try {
            submitTask(data, player, ItemStack.EMPTY);
        } finally {
            there = false;
        }
    }
}
