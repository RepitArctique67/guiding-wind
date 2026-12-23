package com.repit.guidingwind.client;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * The fireflies light up the cave around them. Cheap on purpose: on the client only, at most {@link #MAX} invisible
 * light blocks (vanilla {@code minecraft:light}, level {@link #LEVEL}) along the firefly path near the player, at least
 * 6 blocks apart, re-placed twice a second and only where the path moved. They go only in air and are put back as they
 * were; the server never sees them, and a chunk sent again by the server simply replaces them.
 */
final class FireflyLights {
    private static final int MAX = 5, LEVEL = 10, RANGE = 24, EVERY_TICKS = 10;
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE; // no neighbour updates
    /** Light block position, and the state it replaced. */
    private static final Map<BlockPos, BlockState> PLACED = new HashMap<>();

    private static int timer;
    /** The guide's light level, or 0 for the fireflies' own. */
    private static int bright;

    static void tick(ClientLevel level, LocalPlayer player) {
        int glow = MobGuide.glow();
        if (++timer < (glow > 0 ? 2 : EVERY_TICKS) && glow == bright) return; // a lamp that walks is followed closely
        timer = 0;
        if (glow != bright) { // from the fireflies' light to the guide's, or another strength
            bright = glow;
            put(level, Set.of());
        }
        Set<BlockPos> want = new HashSet<>();
        BlockPos lamp = glow > 0 ? MobGuide.lamp() : null;
        if (lamp != null) { // in its own block, else just above
            for (BlockPos b : new BlockPos[] {lamp, lamp.above(), lamp.below()})
                if (want.isEmpty()
                        && (PLACED.containsKey(b) || level.getBlockState(b).isAir())) want.add(b);
            put(level, want);
            return;
        }
        Vec3[] trail = on(level) ? WindField.trail() : null;
        if (trail != null) {
            BlockPos last = null;
            for (Vec3 v : trail) {
                if (want.size() >= MAX) break;
                if (v.distanceToSqr(player.position()) > RANGE * RANGE) continue;
                BlockPos b = BlockPos.containing(v);
                if (last != null && last.distSqr(b) < 36) continue;
                if (!PLACED.containsKey(b) && !level.getBlockState(b).isAir()) continue;
                want.add(b.immutable());
                last = b;
            }
        }
        put(level, want);
    }

    /** These lights and no others: the new ones first, so that nothing blinks. */
    private static void put(ClientLevel level, Set<BlockPos> want) {
        for (BlockPos b : want) {
            if (PLACED.containsKey(b)) continue;
            PLACED.put(b, level.getBlockState(b));
            level.setBlock(
                    b, Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, bright > 0 ? bright : LEVEL), FLAGS);
        }
        PLACED.entrySet().removeIf(e -> {
            if (want.contains(e.getKey())) return false;
            if (level.getBlockState(e.getKey()).is(Blocks.LIGHT)) level.setBlock(e.getKey(), e.getValue(), FLAGS);
            return true;
        });
    }

    /** Only while fireflies are what shows the way here: not for a creature that guides, nor for another wind. */
    private static boolean on(ClientLevel level) {
        if (!ClientConfig.FIREFLY_LIGHT.get()
                || !WindGuide.active()
                || level.dimensionType().hasCeiling()) return false;
        return !MobGuide.leads() && WindGuide.styleNow(level).equals("firefly");
    }

    /** Leaving the world: the level is gone, nothing to put back. */
    static void forget() {
        PLACED.clear();
        timer = 0;
    }

    private FireflyLights() {}
}
