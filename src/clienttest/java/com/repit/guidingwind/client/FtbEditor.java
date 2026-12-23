package com.repit.guidingwind.client;

import com.repit.guidingwind.GuidingWind;
import dev.ftb.mods.ftblibrary.config.ConfigGroup;
import dev.ftb.mods.ftblibrary.config.ui.EditConfigScreen;
import dev.ftb.mods.ftbquests.client.ClientQuestFile;
import dev.ftb.mods.ftbquests.quest.Chapter;
import dev.ftb.mods.ftbquests.quest.Quest;
import dev.ftb.mods.ftbquests.quest.QuestObjectBase;
import dev.ftb.mods.ftbquests.quest.reward.RewardTypes;
import dev.ftb.mods.ftbquests.quest.task.TaskTypes;

/** The settings screen of a task or a reward, as the FTB Quests editor opens it. */
final class FtbEditor {
    static void open(String kind) {
        var file = ClientQuestFile.INSTANCE;
        Quest q = new Quest(1, new Chapter(2, file, file.getDefaultChapterGroup()));
        var id = GuidingWind.id(kind);
        QuestObjectBase o = TaskTypes.TYPES.containsKey(id)
                ? TaskTypes.TYPES.get(id).createTask(3, q)
                : RewardTypes.TYPES.get(id).createReward(3, q);
        ConfigGroup group = new ConfigGroup("ftbquests", accepted -> {});
        o.fillConfigGroup(o.createSubGroup(group));
        new EditConfigScreen(group).openGui();
    }
}
