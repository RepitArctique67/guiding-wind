package com.repit.guidingwind.client;

import com.repit.guidingwind.client.screen.CompassScreen;
import com.repit.guidingwind.network.BoardRequestPayload;
import com.repit.guidingwind.network.DimensionPlacesPayload;
import com.repit.guidingwind.network.GuidePayload;
import com.repit.guidingwind.network.OpenCompassPayload;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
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

    private ClientHooks() {}
}
