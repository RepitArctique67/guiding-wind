package com.repit.guidingwind.block;

import com.repit.guidingwind.config.CommonConfig;
import com.repit.guidingwind.config.ServerConfig;
import com.repit.guidingwind.guide.PresenceHistory;
import com.repit.guidingwind.network.SoulTrailsPayload;
import com.repit.guidingwind.registry.ModRegistry;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.network.PacketDistributor;

/** Ticks of the soul lantern: server = life drain and ghost trails; client = the soul spiral on the ground. */
public class SoulLanternBlockEntity extends BlockEntity {
    private int age;

    public SoulLanternBlockEntity(BlockPos pos, BlockState state) {
        super(ModRegistry.SOUL_LANTERN_BE.get(), pos, state);
    }

    public static int radius() {
        return ServerConfig.LANTERN_RADIUS.get();
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, SoulLanternBlockEntity be) {
        if (!CommonConfig.SOUL_LANTERN.get() || !(level instanceof ServerLevel sl)) return;
        be.age++;
        int radius = radius();
        var area = new AABB(pos).inflate(radius, 4, radius);
        var players = sl.getEntitiesOfClass(ServerPlayer.class, area, p -> !p.isSpectator());
        if (players.isEmpty()) return;
        // The lantern feeds on the living: half a heart every few seconds, never below half a heart.
        if (be.age % ServerConfig.LANTERN_DRAIN_TICKS.get() == 0) {
            for (ServerPlayer p : players) {
                if (!p.getAbilities().instabuild && p.getHealth() > 1.5f) p.setHealth(p.getHealth() - 1);
            }
        }
        // Every 2 s: the latest passage through the zone (entry to exit), to the players near it.
        if (be.age % 40 == 1) {
            var passage = PresenceHistory.latestPassage(sl, pos, radius);
            var payload = new SoulTrailsPayload(pos, passage == null ? List.of() : List.of(passage));
            for (ServerPlayer p : players) PacketDistributor.sendToPlayer(p, payload);
        }
    }

    /**
     * The circle of souls: only a thin line on the ground at the edge of the lantern's zone (it turns
     * slowly), with souls rising from that line. Nothing inside, so the ghostly passages stay readable.
     */
    public static void clientTick(Level level, BlockPos pos, BlockState state, SoulLanternBlockEntity be) {
        if (!CommonConfig.SOUL_LANTERN.get()) return;
        be.age++;
        var rnd = level.random;
        double cx = pos.getX() + 0.5, cz = pos.getZ() + 0.5, y = pos.getY() + 0.05;
        double radius = VISUAL_RADIUS, turn = be.age * 0.02;
        for (int k = 0; k < 8; k++) { // the line: points spread around the circle, drifting with the turn
            double a = turn + k * Math.PI / 4 + rnd.nextDouble() * Math.PI / 4;
            level.addParticle(
                    ParticleTypes.SOUL_FIRE_FLAME, cx + Math.cos(a) * radius, y, cz + Math.sin(a) * radius, 0, 0, 0);
        }
        if (be.age % 3 == 0) { // a soul leaves the line and rises, turning along it
            double angle = rnd.nextDouble() * Math.PI * 2;
            level.addParticle(
                    ParticleTypes.SOUL,
                    cx + Math.cos(angle) * radius,
                    y + 0.2,
                    cz + Math.sin(angle) * radius,
                    -Math.sin(angle) * 0.03,
                    0.05,
                    Math.cos(angle) * 0.03);
        }
    }

    /** Radius of the drawn circle: the default zone radius (ServerConfig soulLantern.radius). */
    private static final double VISUAL_RADIUS = 8;
}
