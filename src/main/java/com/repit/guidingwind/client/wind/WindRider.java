package com.repit.guidingwind.client.wind;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.repit.guidingwind.client.WindGuide;
import com.repit.guidingwind.client.WindSteer;
import com.repit.guidingwind.client.WindStreakParticle;
import com.repit.guidingwind.mixin.ParticleAccess;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.world.phys.AABB;

/**
 * Any particle of the game or of a mod, carried by the guiding wind. The particle keeps its images and its animation;
 * its own physics (falling, rising, drag) is replaced each tick by the wind's steering, so every choice moves the same.
 * A particle that ends by itself (a bubble out of water) just stops animating: the wind decides how long it lasts.
 */
final class WindRider extends Particle {
    private final Particle inner;
    private final WindDef def;
    private final WindSteer steer;
    private final ParticleRenderType type;
    private boolean counted = true, playing = true;

    WindRider(
            ClientLevel level,
            double x,
            double y,
            double z,
            double vx,
            double vy,
            double vz,
            Particle inner,
            WindDef def) {
        super(level, x, y, z);
        this.inner = inner;
        this.def = def;
        this.steer = new WindSteer(level, x, y, z, vx * def.speed(), vy * def.speed(), vz * def.speed(), random)
                .raise(def.height());
        // The wind's own time, whatever the forward setting.
        this.lifetime = (int) Math.max(
                1, Math.round(WindSteer.life(Math.sqrt(vx * vx + vy * vy + vz * vz), random) * def.lifetime()));
        inner.setLifetime(lifetime + 2); // its animation is spread over the whole ride
        if (def.length() != 1) inner.scale((float) def.length());
        ((ParticleAccess) inner).guidingwind$physics(false);
        this.type = type(inner);
        WindStreakParticle.count(1);
    }

    /** How it is drawn: same images, but see-through allowed (the opacity setting and the soft ends need it). */
    static ParticleRenderType type(Particle particle) {
        return particle.getRenderType() == ParticleRenderType.PARTICLE_SHEET_OPAQUE
                ? ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT
                : particle.getRenderType();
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
        playing = playing && WindParticles.play(inner, steer.xd, steer.yd, steer.zd);
        setPos(x + steer.xd, y + steer.yd, z + steer.zd);
        ParticleAccess a = (ParticleAccess) inner;
        a.guidingwind$xo(xo);
        a.guidingwind$yo(yo);
        a.guidingwind$zo(zo);
        inner.setPos(x, y, z);
        // stuck: fade out
        if (def.speed() > 0 && !steer.step(level, x, y, z, age, null)) lifetime = Math.min(lifetime, age + 12);
    }

    @Override
    public void render(VertexConsumer buffer, Camera camera, float partialTicks) {
        float fade = Math.min(1, Math.min((age + partialTicks) / 6f, (lifetime - age) / 10f));
        inner.render(Look.of(buffer, def, fade * (float) Math.min(1, def.opacity())), camera, partialTicks);
    }

    @Override
    public ParticleRenderType getRenderType() {
        return type;
    }

    @Override
    public AABB getRenderBoundingBox(float partialTicks) {
        return inner.getRenderBoundingBox(partialTicks);
    }

    @Override
    public void remove() {
        super.remove();
        if (counted) {
            counted = false;
            WindStreakParticle.count(-1);
            inner.remove();
        }
    }

    /** Passes vertices on with the wind's opacity, colour and glow (one shared instance: client thread only). */
    private static final class Look implements VertexConsumer {
        private static final Look ONE = new Look();
        private VertexConsumer to;
        private float alpha;
        private int tint, glow;

        static Look of(VertexConsumer to, WindDef def, float alpha) {
            ONE.to = to;
            ONE.alpha = Math.max(0, alpha);
            ONE.tint = def.tint();
            ONE.glow = def.light() << 4;
            return ONE;
        }

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            to.addVertex(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            to.setColor(r * (tint >> 16 & 255) / 255, g * (tint >> 8 & 255) / 255, b * (tint & 255) / 255, (int)
                    (a * alpha));
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            to.setUv(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            to.setUv1(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            to.setUv2(Math.max(u, glow), v);
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            to.setNormal(x, y, z);
            return this;
        }
    }
}
