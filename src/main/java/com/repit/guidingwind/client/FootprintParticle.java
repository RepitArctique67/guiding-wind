package com.repit.guidingwind.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.*;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * A red footprint lying flat on the ground (horizontal quad, not a billboard), turned toward the
 * way to the tracked mob. Spawned by {@link FootprintTrail}: velocity x/z = heading, velocity y =
 * foot (+1 right, -1 left: the left one is the mirrored sprite).
 * <ul>
 *   <li>The print is living flesh pressed into the earth: an 8-frame loop where its rim breathes and
 *       its veins pulse (tools/FootprintTextures.java), each print at its own rhythm.</li>
 *   <li>A low glowing wall rises from its edges: the outline sprite drawn in {@link #LAYERS} thin layers
 *       up to {@link #BEAM_HEIGHT}, more transparent the higher they are, so it stays close to the ground.</li>
 *   <li>Full bright and opaque enough to read in daylight; fades in, stays, fades out. Nothing is
 *       allocated per tick or per frame.</li>
 * </ul>
 */
public class FootprintParticle extends TextureSheetParticle {

    private static final float HALF = 0.25f, LIFT = 0.015f, MAX_ALPHA = 1.0f;
    private static final float BEAM_HEIGHT = 0.22f, BEAM_ALPHA = 0.5f;
    private static final int LAYERS = 6, FRAMES = 8, FRAME_TICKS = 3;
    private static final int FADE_IN = 5, FADE_OUT = 30, LIGHT = LightTexture.FULL_BRIGHT;

    private final SpriteSet sprites;
    /** Half-axes of the quad: A along the heading (toes forward), B across. */
    private final float ax, az, bx, bz;

    private final boolean left;
    private final int phase;
    private TextureAtlasSprite glow;

    protected FootprintParticle(
            ClientLevel level, double x, double y, double z, double hx, double foot, double hz, SpriteSet sprites) {
        super(level, x, y, z);
        this.sprites = sprites;
        double h = Math.sqrt(hx * hx + hz * hz);
        if (h < 1.0E-6) {
            hx = 1;
            hz = 0;
            h = 1;
        }
        hx /= h;
        hz /= h;
        float jitter = (random.nextFloat() - 0.5f) * 0.12f; // prints are never perfectly aligned
        double cos = Math.cos(jitter), sin = Math.sin(jitter);
        double fx = hx * cos - hz * sin, fz = hx * sin + hz * cos;
        this.ax = (float) fx * HALF;
        this.az = (float) fz * HALF;
        this.bx = (float) -fz * HALF; // right-hand side of the walker
        this.bz = (float) fx * HALF;
        this.left = foot < 0;
        this.phase = random.nextInt(FRAMES);
        this.xd = this.yd = this.zd = 0;
        this.hasPhysics = false;
        this.gravity = 0;
        this.lifetime = 80 + random.nextInt(16);
        if (WindGuide.dark) setColor(0.22f, 0.16f, 0.24f); // divination: black marks with a hint of violet
        this.alpha = 0;
        updateSprites();
    }

    /** Sprite list: 0..7 the print frames, 8..15 the matching outline frames (see particles/footprint.json). */
    private void updateSprites() {
        int f = (age / FRAME_TICKS + phase) % FRAMES;
        setSprite(sprites.get(f, 2 * FRAMES - 1));
        glow = sprites.get(FRAMES + f, 2 * FRAMES - 1);
    }

    @Override
    public void tick() {
        xo = x;
        yo = y;
        zo = z; // never moves
        if (age++ >= lifetime) {
            remove();
            return;
        }
        if (!WindGuide.visible()) lifetime = Math.min(lifetime, age + 10); // compass put away: fade out quickly
        float in = age / (float) FADE_IN, out = (lifetime - age) / (float) FADE_OUT;
        alpha = MAX_ALPHA * Mth.clamp(Math.min(in, out), 0f, 1f);
        if (age % FRAME_TICKS == 0) updateSprites();
    }

    @Override
    public void render(VertexConsumer buffer, Camera camera, float partialTicks) {
        Vec3 cam = camera.getPosition();
        float px = (float) (x - cam.x()), py = (float) (y + LIFT - cam.y()), pz = (float) (z - cam.z());
        quad(buffer, px, py, pz, getU0(), getU1(), getV0(), getV1(), alpha);
        if (glow == null) return;
        // The low beam: the outline repeated in thin layers, fading out as it rises.
        float gu0 = glow.getU0(), gu1 = glow.getU1(), gv0 = glow.getV0(), gv1 = glow.getV1();
        for (int i = 1; i <= LAYERS; i++) {
            float k = i / (float) LAYERS;
            quad(buffer, px, py + k * BEAM_HEIGHT, pz, gu0, gu1, gv0, gv1, alpha * BEAM_ALPHA * (1 - k) * (1 - k));
        }
    }

    /** One flat quad of the print's size at height py, both faces (left foot = mirrored sprite). */
    private void quad(
            VertexConsumer buffer,
            float px,
            float py,
            float pz,
            float su0,
            float su1,
            float v0,
            float v1,
            float alpha) {
        if (alpha <= 0.004f) return;
        float u0 = left ? su1 : su0, u1 = left ? su0 : su1;
        // Corners: back-left, back-right, front-right, front-left (v0 = toes = front).
        float blx = px - ax - bx, blz = pz - az - bz, brx = px - ax + bx, brz = pz - az + bz;
        float frx = px + ax + bx, frz = pz + az + bz, flx = px + ax - bx, flz = pz + az - bz;
        vertex(buffer, blx, py, blz, u0, v1, alpha);
        vertex(buffer, flx, py, flz, u0, v0, alpha);
        vertex(buffer, frx, py, frz, u1, v0, alpha);
        vertex(buffer, brx, py, brz, u1, v1, alpha);
        // Other face (reverse winding), in case the shader culls back faces.
        vertex(buffer, brx, py, brz, u1, v1, alpha);
        vertex(buffer, frx, py, frz, u1, v0, alpha);
        vertex(buffer, flx, py, flz, u0, v0, alpha);
        vertex(buffer, blx, py, blz, u0, v1, alpha);
    }

    private void vertex(VertexConsumer b, float x, float y, float z, float u, float v, float a) {
        b.addVertex(x, y, z).setUv(u, v).setColor(rCol, gCol, bCol, a).setLight(LIGHT);
    }

    @Override
    protected int getLightColor(float partialTick) {
        return LIGHT;
    }

    /** The beam rises a little above the print: keep it from being culled too early at screen edges. */
    @Override
    public AABB getRenderBoundingBox(float partialTicks) {
        return getBoundingBox().inflate(HALF * 1.5, BEAM_HEIGHT + 0.1, HALF * 1.5);
    }

    @Override
    public ParticleRenderType getRenderType() {
        return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
    }

    public record Provider(SpriteSet sprites) implements ParticleProvider<SimpleParticleType> {
        @Override
        public @Nullable Particle createParticle(
                SimpleParticleType type,
                ClientLevel level,
                double x,
                double y,
                double z,
                double vx,
                double vy,
                double vz) {
            return new FootprintParticle(level, x, y, z, vx, vy, vz, sprites);
        }
    }
}
