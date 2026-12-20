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

/** The remembered aircraft (Create Aeronautics), nearest first. */
final class AircraftPage extends ListPage {
    AircraftPage(CompassScreen book, Category chapter) {
        super(book, chapter);
    }

    @Override
    void build(String q, List<String> modTokens) {
        if (CompassScreen.SOON.contains(chapter.key())) return; // the mod is not here
        var me = minecraft.player;
        String prefix = com.repit.guidingwind.compat.aeronautics.AeronauticsCompat.AIRCRAFT_MARK + "/";
        book.atlas.stream().filter(m -> m.id().startsWith(prefix))
                .sorted(Comparator.comparingDouble(m -> me == null ? 0 : me.distanceToSqr(m.pos().getX() + 0.5, me.getY(), m.pos().getZ() + 0.5)))
                .forEach(m -> {
                    int dist = me == null ? 0 : (int) Math.sqrt(me.distanceToSqr(m.pos().getX() + 0.5, me.getY(), m.pos().getZ() + 0.5));
                    String id = m.id();
                    shown.add(new Row(Kind.ACTION, null, 0, Component.literal(m.name()), Component.translatable("screen.guidingwind.atlas.row", dist).getString(),
                            new ItemStack(Items.ELYTRA), "", () -> PacketDistributor.sendToServer(new com.repit.guidingwind.network.AtlasRoutePayload(id)), "", null, -1));
                });
    }

    @Override
    String emptyKey() {
        return CompassScreen.SOON.contains(chapter.key()) ? "screen.guidingwind.soon.aircraft" : "screen.guidingwind.aircraft.empty";
    }
}
