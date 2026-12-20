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

/** Astronomy: the echo fragments won by finding constellations. */
final class AstronomyPage extends ListPage {
    AstronomyPage(CompassScreen book, Category chapter) {
        super(book, chapter);
    }

    @Override
    void build(String q, List<String> modTokens) {
        if (progress.echoes() > 0) shown.add(new Row(Kind.ACTION, null, 0, Component.translatable("screen.guidingwind.astronomy.use"),
                Component.translatable("screen.guidingwind.astronomy.count", progress.echoes()).getString(), new ItemStack(Items.ECHO_SHARD), "",
                () -> PacketDistributor.sendToServer(new com.repit.guidingwind.network.UseEchoPayload()), "", null, -1));
    }

    @Override
    String emptyKey() {
        return "screen.guidingwind.astronomy.empty";
    }

    @Override
    boolean searchable() {
        return false;
    }
}
