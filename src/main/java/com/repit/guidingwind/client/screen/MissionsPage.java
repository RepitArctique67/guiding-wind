package com.repit.guidingwind.client.screen;

import static com.repit.guidingwind.client.screen.Ink.*;

import com.repit.guidingwind.client.screen.CompassScreen.*;
import com.repit.guidingwind.network.*;
import java.util.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.*;
import net.minecraft.world.item.*;
import net.neoforged.neoforge.network.PacketDistributor;

/** The active missions (Bountiful, QuestLog) on the left; on the right the ways the server found for the one chosen, and where they lead. */
final class MissionsPage extends SplitPage {
    private final PreviewView view = new PreviewView(this);

    MissionsPage(CompassScreen book, Category chapter) {
        super(book, chapter);
    }

    @Override
    void build(String query, List<String> modTokens) {
        for (var mission : book.missions) {
            if (!query.isEmpty()
                    && !mission.title().getString().toLowerCase(Locale.ROOT).contains(query)) continue;
            String ways = Component.translatable(
                            mission.routes().isEmpty()
                                    ? "screen.guidingwind.missions.noroute"
                                    : "screen.guidingwind.missions.routes",
                            mission.routes().size())
                    .getString();
            shown.add(new Row(
                    Kind.MISSION,
                    null,
                    0,
                    mission.title(),
                    mission.source().getString() + ", " + ways,
                    mission.icon(),
                    "",
                    null,
                    "",
                    mission.key(),
                    0));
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

    private OpenCompassPayload.MissionEntry mission() {
        for (var m : book.missions) if (chosen != null && m.key().equals(chosen.missionKey())) return m;
        return null;
    }

    private OpenCompassPayload.RouteEntry route() {
        var m = mission();
        return m == null || m.routes().isEmpty()
                ? null
                : m.routes().get(Math.min(way, m.routes().size() - 1));
    }

    @Override
    void changed() {
        wayChanged();
    }

    @Override
    void wayChanged() {
        var r = route();
        view.show(
                r == null
                                || r.view().isEmpty()
                                || r.view().startsWith("mob:")
                                || r.view().startsWith("item:")
                        ? (String) null
                        : r.view());
    }

    @Override
    String under() {
        var m = mission();
        return m == null ? "" : m.source().getString();
    }

    @Override
    void drawView(GuiGraphics graphics, int mouseX, int mouseY) {
        var mission = mission();
        if (mission == null) return;
        var route = route();
        int end = route == null ? bottom : waysTop(mission.routes().size()) - 2;
        if (route == null || route.view().isEmpty()) drawIcon(graphics, mission.icon(), rx + RW / 2, (top + end) / 2);
        else if (route.view().startsWith("mob:")) drawMob(graphics, route.view().substring(4), mission.icon(), end - 6);
        else if (route.view().startsWith("item:")) { // the block one goes back to
            var item = BuiltInRegistries.ITEM
                    .getOptional(ResourceLocation.tryParse(route.view().substring(5)))
                    .orElse(Items.AIR);
            drawIcon(graphics, item == Items.AIR ? mission.icon() : new ItemStack(item), rx + RW / 2, (top + end) / 2);
        } else view.draw(graphics, top, end, mouseX, mouseY);
        if (route != null) drawWays(graphics, mission.routes(), mouseX, mouseY);
    }

    @Override
    int price() {
        var r = route();
        return r == null ? 0 : rowCost(r);
    }

    @Override
    Component hindrance() {
        return route() == null ? Component.translatable("screen.guidingwind.missions.noroute") : super.hindrance();
    }

    @Override
    void leave() {
        PacketDistributor.sendToServer(new SelectMissionRoutePayload(chosen.missionKey(), way));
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
