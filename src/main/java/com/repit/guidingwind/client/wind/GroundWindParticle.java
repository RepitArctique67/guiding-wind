package com.repit.guidingwind.client.wind;

import com.repit.guidingwind.client.WindGuide;
import com.repit.guidingwind.client.WindSteer;
import com.repit.guidingwind.client.WindStreakParticle;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.SimpleParticleType;

/**
 * The ground families of the wind packs. A dust ball rolls on the ground toward the target (it follows the floor up
 * and down, its frames turn as it goes). A mist wisp hovers low over the ground, see-through. Both take their way and
 * their pace from the guiding wind ({@link WindSteer}), only their height is the ground's, and read their wind pack (size, lifetime, speed, opacity, tint, glow).
 */
public class GroundWindParticle extends TextureSheetParticle {
    private final SpriteSet sprites;
    private final boolean mist;
    private final WindDef def;
    private final float hover, maxAlpha;
    private final WindSteer steer;
    private double rolled;
    private boolean counted = true;

    GroundWindParticle(
            ClientLevel level,
            double x,
            double y,
            double z,
            double vx,
            double vy,
            double vz,
            SpriteSet sprites,
            boolean mist) {
        super(level, x, y, z);
        this.sprites = sprites;
        this.mist = mist;
        this.def = WindPacks.of(mist ? "mist" : "dust_ball");
        this.steer = new WindSteer(level, x, y, z, vx * def.speed(), 0, vz * def.speed(), random, true);
        this.hasPhysics = false;
        this.gravity = 0;
        this.friction = 1;
        this.quadSize =
                (float) ((mist ? 0.9 + random.nextFloat() * 0.5 : 0.18 + random.nextFloat() * 0.06) * def.length());
        this.hover = mist ? 0.35f + random.nextFloat() * 0.45f : quadSize;
        this.lifetime = (int) Math.max(1, steer.life(random) * def.lifetime());
        this.maxAlpha = (float) Math.min(1, (mist ? 0.55 : 1.0) * def.opacity());
        this.alpha = 0;
        int t = def.tint();
        if (t != WindDef.NO_TINT) setColor((t >> 16 & 255) / 255f, (t >> 8 & 255) / 255f, (t & 255) / 255f);
        setSprite(sprites.get(0, 1));
        WindStreakParticle.count(1);
    }

    /** The floor under a point: the first solid block within a few blocks below (caves too). */
    private double floor(double x, double y, double z) {
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int dy = 2; dy >= -6; dy--) {
            cursor.set(x, y + dy, z);
            if (!level.getBlockState(cursor).getCollisionShape(level, cursor).isEmpty()
                    && level.getBlockState(cursor.above())
                            .getCollisionShape(level, cursor.above())
                            .isEmpty()) return cursor.getY() + 1;
        }
        return y - hover;
    }

    @Override
    public void tick() {
        xo = x;
        yo = y;
        zo = z;
        if (age++ >= lifetime) {
            remove();
            return;
        }
        if (!WindGuide.visible()) lifetime = Math.min(lifetime, age + 10); // compass put away: fade out quickly
        // looks over steps; stuck: fade out
        if (!steer.step(level, x, y + 1.2, z, age, null)) lifetime = Math.min(lifetime, age + 12);
        x += steer.xd;
        z += steer.zd;
        double target = floor(x, y, z) + hover;
        y += (target - y) * 0.35; // hug the ground, smoothly over steps
        rolled += Math.sqrt(steer.xd * steer.xd + steer.zd * steer.zd);
        float fade = Math.min(1, Math.min(age / 10f, (lifetime - age) / 15f));
        alpha = maxAlpha * fade;
        if (mist) setSprite(sprites.get((age / 12) % 4, 3));
        else setSprite(sprites.get((int) (rolled / (quadSize * 0.8)) % 8, 7)); // turns as it rolls
    }

    @Override
    public void remove() {
        super.remove();
        if (counted) {
            counted = false;
            WindStreakParticle.count(-1);
        }
    }

    @Override
    public ParticleRenderType getRenderType() {
        return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
    }

    @Override
    protected int getLightColor(float partialTick) {
        int own = super.getLightColor(partialTick);
        return def.light() >= 15
                ? LightTexture.FULL_BRIGHT
                : def.light() > 0 ? Math.max(own & 0xFFFF, def.light() << 4) | (own & 0xFFFF0000) : own;
    }

    public record Provider(SpriteSet sprites, boolean mist) implements ParticleProvider<SimpleParticleType> {
        @Override
        public Particle createParticle(
                SimpleParticleType type,
                ClientLevel level,
                double x,
                double y,
                double z,
                double vx,
                double vy,
                double vz) {
            return new GroundWindParticle(level, x, y, z, vx, vy, vz, sprites, mist);
        }
    }
}
