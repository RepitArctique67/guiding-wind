package com.repit.guidingwind.client;

import com.repit.guidingwind.item.CompassFeature;
import com.repit.guidingwind.network.EchoObservedPayload;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Astronomy, every client tick while guiding: at night under an open sky, the stars show the way
 * IN THE SKY (drawn with the sky, behind everything, at any distance; see {@link SkyGuide}):
 * with Spyglass Astronomy its own stars toward the goal shine brighter (mixin on its Star) and the
 * nearest of the player's constellations is selected; without it, a small constellation of ours.
 * Watching our constellation through a spyglass for 3 s gives an echo fragment (once per night).
 */
final class StarGuide {
    private static int watched;

    static void tick(ClientLevel level, LocalPlayer player, BlockPos aim, boolean visible) {
        long time = level.getDayTime() % 24000;
        boolean night = time > 12500 && time < 23500; // from dusk to dawn
        double dx = aim.getX() + 0.5 - player.getX(),
                dz = aim.getZ() + 0.5 - player.getZ(),
                h = Math.sqrt(dx * dx + dz * dz);
        visible = visible && CompassFeature.STARS.allowedFor(player); // needs the Stars upgrade (nether star)
        if (!visible || !night || level.dimensionType().hasCeiling() || h < 32) {
            SkyGuide.clear();
            watched = 0;
            return;
        }
        dx /= h;
        dz /= h;
        SkyGuide.point(dx, dz);
        // The rune in the sky: discovered by watching it through the spyglass for 3 seconds.
        Vec3 dir = SkyGuide.direction();
        if (player.isScoping()
                && level.canSeeSky(player.blockPosition().above())
                && player.getLookAngle().dot(dir) > Math.cos(Math.toRadians(8))) {
            if (++watched == 60) PacketDistributor.sendToServer(new EchoObservedPayload());
        } else {
            watched = 0;
        }
    }

    private StarGuide() {}
}
