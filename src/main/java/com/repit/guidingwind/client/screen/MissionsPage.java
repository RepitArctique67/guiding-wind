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

/** The active missions (Bountiful, QuestLog) and the routes the server found for each. */
final class MissionsPage extends ListPage {
    MissionsPage(CompassScreen book, Category chapter) {
        super(book, chapter);
    }

    @Override
    void build(String q, List<String> modTokens) {
        for (var m : book.missions) {
            if (!q.isEmpty() && !m.title().getString().toLowerCase(Locale.ROOT).contains(q)) continue;
            boolean folded = CompassScreen.FOLDED_MISSIONS.contains(m.key());
            String sub = m.source().getString() + " · " + (m.routes().isEmpty()
                    ? Component.translatable("screen.guidingwind.missions.noroute").getString()
                    : Component.translatable("screen.guidingwind.missions.routes", m.routes().size()).getString());
            shown.add(new Row(Kind.MISSION, null, 0, m.title(), sub, m.icon(), "", null, "", m.key(), folded ? 1 : 0));
            if (folded) continue;
            for (int i = 0; i < m.routes().size(); i++) {
                var r = m.routes().get(i);
                shown.add(new Row(Kind.ROUTE, null, rowCost(r), r.label(), "", ItemStack.EMPTY, "", null, "", m.key(), i));
            }
        }
    }

    /** Route price as stored in a Row: XP levels as is, health points (hearts) as a negative number. */
    static int rowCost(OpenCompassPayload.RouteEntry r) {
        return r.hearts() ? -r.cost() : r.cost();
    }

    @Override
    String emptyKey() {
        return book.missions.isEmpty() ? "screen.guidingwind.missions.empty" : "screen.guidingwind.empty";
    }

    @Override
    void choose(Row r) {
        if (r.kind() != Kind.MISSION) { super.choose(r); return; }
        if (!CompassScreen.FOLDED_MISSIONS.remove(r.missionKey())) CompassScreen.FOLDED_MISSIONS.add(r.missionKey());
        refresh();
    }
}
