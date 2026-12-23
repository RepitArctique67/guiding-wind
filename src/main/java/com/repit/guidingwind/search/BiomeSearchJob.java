package com.repit.guidingwind.search;

import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.border.WorldBorder;
import org.jetbrains.annotations.Nullable;

/**
 * Nearest biome by sampling the biome noise in square rings. Nothing is loaded or generated:
 * it is a pure function of the seed, the same computation world generation threads do, so it is
 * safe off the server thread. Goes on until nothing nearer than the best hit is left.
 */
public final class BiomeSearchJob implements SearchJob {

    private final WorldBorder border;
    private final BiomeSource source;
    private final Climate.Sampler sampler;
    private final Predicate<Holder<Biome>> matcher;
    private final BlockPos origin;
    private final int step, maxRadius;
    private final int[] yValues;
    private int ring, x, z;
    private long bestDistSq = Long.MAX_VALUE;
    private BlockPos best;

    public BiomeSearchJob(
            ServerLevel level, BlockPos origin, Predicate<Holder<Biome>> matcher, int step, int maxRadius) {
        this.source = level.getChunkSource().getGenerator().getBiomeSource();
        this.sampler = level.getChunkSource().randomState().sampler();
        this.matcher = matcher;
        this.origin = origin;
        this.step = step;
        this.maxRadius = maxRadius;
        this.border = level.getWorldBorder();
        int low = level.getMinBuildHeight() + 1, high = level.getMaxBuildHeight();
        // a player may be above the sky or under the world
        this.yValues = Mth.outFromOrigin(Mth.clamp(origin.getY(), low, high - 1), low, high, 64)
                .toArray();
    }

    @Override
    public boolean step() {
        if (ring * step > maxRadius) return true;
        if (best != null) {
            long lower = (long) Math.max(0, ring - 1) * step;
            if (lower * lower > bestDistSq) return true;
        }
        if (ring == 0 || Math.abs(x) == ring || Math.abs(z) == ring) {
            int bx = origin.getX() + x * step, bz = origin.getZ() + z * step;
            long dx = bx - origin.getX(), dz = bz - origin.getZ(), distance = dx * dx + dz * dz;
            // nearer than what was found, and within reach
            if (distance < bestDistSq && border.isWithinBounds(bx, bz))
                for (int y : yValues) {
                    if (matcher.test(source.getNoiseBiome(
                            QuartPos.fromBlock(bx), QuartPos.fromBlock(y), QuartPos.fromBlock(bz), sampler))) {
                        bestDistSq = distance;
                        best = new BlockPos(bx, y, bz);
                        break;
                    }
                }
        }
        if (++z > ring) {
            if (++x > ring) {
                ring++;
                x = -ring;
            }
            z = -ring;
        }
        return false;
    }

    @Override
    public @Nullable BlockPos result() {
        return best;
    }

    @Override
    public int radius() {
        return ring * step;
    }
}
