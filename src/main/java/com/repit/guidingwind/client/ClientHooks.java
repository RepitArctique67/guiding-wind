package com.repit.guidingwind.client;

import com.repit.guidingwind.network.GuidePayload;
import com.repit.guidingwind.network.OpenCompassPayload;
import net.minecraft.client.Minecraft;

/** Client entry points called from common code. Only ever invoked on the physical client. */
public final class ClientHooks {

    public static void openCompass(OpenCompassPayload payload) {
        Minecraft.getInstance().setScreen(new com.repit.guidingwind.client.screen.CompassScreen(payload.entries(), payload.missions(), payload.progress(), payload.divination(), payload.atlas(), payload.extra()));
    }

    public static void onPlaces(com.repit.guidingwind.network.DimensionPlacesPayload p) {
        if (Minecraft.getInstance().screen instanceof com.repit.guidingwind.client.screen.CompassScreen book) book.places(p.dimension(), p.places());
    }

    public static void onGuide(GuidePayload payload) {
        switch (payload.action()) {
            case START -> { GuideDef.imposed = payload.who().isEmpty() ? null : payload.who(); WindGuide.dark = payload.dark(); WindGuide.start(payload.pos(), payload.tracks()); }
            case STOP -> WindGuide.stop();
            case ARRIVED -> WindGuide.arrived(payload.pos());
            case GUST -> WindGuide.playGust();
            case UPDATE -> { WindGuide.dark = payload.dark(); WindGuide.update(payload.pos(), payload.tracks()); }
        }
    }

    public static void useCompass(boolean sneaking) {
        if (!sneaking && WindGuide.active()) WindGuide.requestGust();
        else net.neoforged.neoforge.network.PacketDistributor.sendToServer(new com.repit.guidingwind.network.BoardRequestPayload());
    }

    public static void onExitRoute(java.util.List<net.minecraft.core.BlockPos> route) {
        WindField.setRoute(route);
        if (!WindGuide.exitMode()) WindGuide.setEntrance(route.isEmpty() ? null : route.get(0));
    }

    /** A creature shows the way instead of the wind. */
    public static boolean creatureLeads() {
        return MobGuide.on();
    }

    private ClientHooks() {}
}
