package com.repit.guidingwind.compat.ftbquests;

import com.repit.guidingwind.quest.QuestTarget;
import dev.ftb.mods.ftblibrary.config.ConfigGroup;
import dev.ftb.mods.ftbquests.quest.Quest;
import dev.ftb.mods.ftbquests.quest.TeamData;
import dev.ftb.mods.ftbquests.quest.task.Task;
import dev.ftb.mods.ftbquests.quest.task.TaskType;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** Capture creatures with the Wind Lasso. */
public final class CaptureTask extends Task {
    static TaskType type;
    String creature = "";
    private int count = 1;

    public CaptureTask(long id, Quest quest) {
        super(id, quest);
    }

    @Override
    public TaskType getType() {
        return type;
    }

    @Override
    public long getMaxProgress() {
        return count;
    }

    @Override
    public void writeData(CompoundTag nbt, HolderLookup.Provider provider) {
        super.writeData(nbt, provider);
        nbt.putString("entity", creature);
        nbt.putInt("value", count);
    }

    @Override
    public void readData(CompoundTag nbt, HolderLookup.Provider provider) {
        super.readData(nbt, provider);
        creature = nbt.getString("entity");
        count = Math.max(1, nbt.getInt("value"));
    }

    @Override
    public void writeNetData(RegistryFriendlyByteBuf buffer) {
        super.writeNetData(buffer);
        buffer.writeUtf(creature);
        buffer.writeVarInt(count);
    }

    @Override
    public void readNetData(RegistryFriendlyByteBuf buffer) {
        super.readNetData(buffer);
        creature = buffer.readUtf();
        count = buffer.readVarInt();
    }

    @Override
    public void fillConfigGroup(ConfigGroup config) {
        super.fillConfigGroup(config);
        config.addString("entity", creature, v -> creature = v.trim(), "").setNameKey("guidingwind.ftb.creature");
        config.addInt("value", count, v -> count = v, 1, 1, 1000).setNameKey("guidingwind.ftb.count");
    }

    @Override
    public MutableComponent getAltTitle() {
        return creature.isBlank()
                ? Component.translatable("guidingwind.ftb.title.capture_any", count)
                : Component.translatable(
                        "guidingwind.ftb.title.capture", count, new QuestTarget.Creature(creature).describe());
    }

    void captured(TeamData data) {
        if (checkTaskSequence(data)) data.addProgress(this, 1);
    }
}
