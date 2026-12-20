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
final class MissionsPage extends SplitPage {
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

    private final PreviewView view = new PreviewView(this);

    private OpenCompassPayload.MissionEntry mission() {
        for (var m : book.missions) if (m.key().equals(chosen.missionKey())) return m;
        return null;
    }

    /** The route chosen, null on the mission's own line. */
    private OpenCompassPayload.RouteEntry route() {
        var m = chosen.kind() == Kind.ROUTE ? mission() : null;
        return m == null || chosen.route() >= m.routes().size() ? null : m.routes().get(chosen.route());
    }

    @Override
    void changed() {
        var r = chosen == null ? null : route();
        view.show(r == null || r.view().isEmpty() || r.view().startsWith("mob:") ? (String) null : r.view());
    }

    @Override
    String under() {
        var m = chosen.kind() == Kind.ROUTE ? mission() : null;
        return m == null ? chosen.subtitle() : m.title().getString();
    }

    @Override
    void drawView(GuiGraphics g, int mouseX, int mouseY) {
        var r = route();
        var m = mission();
        if (r != null && r.view().startsWith("mob:")) drawMob(g, r.view().substring(4), m.icon(), bottom - 12);
        else if (r != null && !r.view().isEmpty()) view.draw(g, top, bottom, mouseX, mouseY);
        else if (m != null) drawIcon(g, m.icon(), rx + RW / 2, top + FRAME_H / 2);
    }

    @Override
    Component hindrance() {
        if (chosen.kind() == Kind.ROUTE) return super.hindrance();
        var m = mission();
        return Component.translatable(m == null || m.routes().isEmpty() ? "screen.guidingwind.missions.noroute" : "screen.guidingwind.missions.pick");
    }

    @Override
    void leave() {
        PacketDistributor.sendToServer(new SelectMissionRoutePayload(chosen.missionKey(), chosen.route()));
    }

    /** A mission folds its routes; a route is shown, then taken. */
    @Override
    void choose(Row r) {
        super.choose(r);
        if (r.kind() != Kind.MISSION) return;
        if (!CompassScreen.FOLDED_MISSIONS.remove(r.missionKey())) CompassScreen.FOLDED_MISSIONS.add(r.missionKey());
        refresh();
    }

    @Override
    void dragView(double dx, double dy) {
        super.dragView(dx, dy);
        view.turn(dx, dy);
    }

    @Override
    void zoomView(double sy) {
        view.zoom(sy);
    }
}
