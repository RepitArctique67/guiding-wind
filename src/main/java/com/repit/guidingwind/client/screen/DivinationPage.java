package com.repit.guidingwind.client.screen;

import static com.repit.guidingwind.client.screen.Ink.*;

import com.repit.guidingwind.client.screen.CompassScreen.*;
import com.repit.guidingwind.network.*;
import com.repit.guidingwind.target.CompassTarget;
import java.util.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.*;
import net.minecraft.world.item.*;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.network.PacketDistributor;

/** Divination: who the souls carried can sense. */
final class DivinationPage extends ListPage {
    DivinationPage(CompassScreen book, Category chapter) {
        super(book, chapter);
    }

    @Override
    void build(String q, List<String> modTokens) {
        if (book.divination.soul() > 0) for (var t : book.divination.targets()) {
            if (!q.isEmpty() && !t.name().toLowerCase(Locale.ROOT).contains(q)) continue;
            var uuid = t.uuid();
            shown.add(new Row(Kind.ACTION, null, 0, Component.literal(t.name()),
                    Component.translatable("screen.guidingwind.divination.row", book.divination.soul(), book.divination.radius()).getString(),
                    new ItemStack(Items.SOUL_LANTERN), "", () -> PacketDistributor.sendToServer(new com.repit.guidingwind.network.DivinePayload(uuid)), "", null, -1));
        }
    }

    @Override
    String emptyKey() {
        return book.divination.soul() <= 0 ? "screen.guidingwind.divination.nosoul" : "screen.guidingwind.divination.nobody";
    }
}
