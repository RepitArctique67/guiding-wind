package com.repit.guidingwind.client;

import com.repit.guidingwind.client.screen.CompassScreen;
import com.repit.guidingwind.client.screen.PreviewView;
import com.repit.guidingwind.client.wind.WindRules;
import com.repit.guidingwind.network.BoardRequestPayload;
import com.repit.guidingwind.network.DimensionPlacesPayload;
import com.repit.guidingwind.network.GroupMembersPayload;
import com.repit.guidingwind.network.GuideAccessPayload;
import com.repit.guidingwind.network.GuidePayload;
import com.repit.guidingwind.network.OpenCompassPayload;
import com.repit.guidingwind.network.SoulTrailsPayload;
import com.repit.guidingwind.network.StructurePreviewPayload;
import com.repit.guidingwind.network.WindRulesPayload;
import com.repit.guidingwind.network.WindSharePayload;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

/** Client entry points called from common code. Only ever invoked on the physical client. */
public final class ClientHooks {

    public static void openCompass(OpenCompassPayload payload) {
        Minecraft.getInstance()
                .setScreen(new CompassScreen(
                        payload.entries(),
                        payload.missions(),
                        payload.progress(),
                        payload.divination(),
                        payload.atlas(),
                        payload.extra()));
    }

    public static void onPlaces(DimensionPlacesPayload p) {
        if (Minecraft.getInstance().screen instanceof CompassScreen book) book.places(p.dimension(), p.places());
    }

    public static void onGuide(GuidePayload payload) {
        switch (payload.action()) {
            case START -> {
                JourneyStyle.set(payload.look());
                WindGuide.start(payload.pos(), payload.tracks());
                WindGuide.dark = payload.dark();
            }
            case STOP -> WindGuide.stoppedByServer();
            case ARRIVED -> WindGuide.arrived(payload.pos());
            case GUST -> WindGuide.playGust();
            case UPDATE -> WindGuide.update(payload.pos(), payload.tracks(), payload.dark());
        }
    }

    public static void useCompass(boolean sneaking) {
        if (!sneaking && WindGuide.active()) WindGuide.requestGust();
        else PacketDistributor.sendToServer(new BoardRequestPayload());
    }

    public static void onExitRoute(List<BlockPos> route) {
        WindGuide.route(route);
    }

    /** A creature shows the way instead of the wind. */
    public static boolean creatureLeads() {
        return MobGuide.on();
    }

    public static void onWindRules(WindRulesPayload p) {
        WindRules.apply(p.shared(), p.blacklist(), p.maxDensity());
    }

    /** The wind of a guided player nearby. */
    public static void onSharedWind(WindSharePayload p) {
        WindRules.remote(p.player(), p.style(), new Vec3(p.x(), p.y(), p.z()));
    }

    public static void onSouls(SoulTrailsPayload p) {
        SoulGhosts.set(p.lantern(), p.passages());
    }

    public static void onGuideAccess(GuideAccessPayload p) {
        GuideAccess.set(p.posters(), p.free(), p.locked(), p.tweaks());
    }

    public static void onPreview(StructurePreviewPayload p) {
        PreviewView.onPreview(p.structure(), p.voxels(), p.locked(), p.revealCost());
    }

    public static void onMembers(GroupMembersPayload p) {
        PreviewView.onMembers(p.group(), p.members());
    }

    private ClientHooks() {}
}
