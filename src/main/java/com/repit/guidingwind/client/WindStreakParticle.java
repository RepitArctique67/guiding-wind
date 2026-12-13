package com.repit.guidingwind.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.*;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * A thin animated wind streak lying in a FIXED plane chosen at birth: the plane contains the wind
 * direction and faces the camera as it was at that moment. It never re-orients afterwards, so it
 * cannot jiggle or flip as the player moves, and perspective shows the wind truly flowing toward
 * the target. Drawn on both faces. The sprite runs left (back) to right (front = wind direction).
 * <p>
 * Two styles: our own 5 animations, or Windy's sprites when the Windy mod is installed.
 */
public class WindStreakParticle extends TextureSheetParticle {

    public enum Style {
        /** Our pixel art: 5 variants x 32 frames, 64x32 px. Keep in sync with tools/WindTextures.java. */
        OWN(5, 32, 0.5f, 5.0f),
        /** Windy's "wind" sprites: 1 variant x 31 frames, 64x64 px (the line uses the middle band). */
        WINDY(1, 31, 1.0f, 6.0f),
        /** Glowing firefly: 8 looping frames, 16x16 px, tiny camera-facing dot, full bright. */
        FIREFLY(1, 8, 1.0f, 0.22f),
        /** Vanilla bubble (frame 0) then its 5-frame pop at the end of life. */
        BUBBLE(1, 6, 1.0f, 0.14f),
        /** Ablaze version of OWN for hot dimensions (wind_streak_fire_*), full bright. */
        OWN_FIRE(5, 32, 0.5f, 5.0f),
        /** Windy's sprites recoloured to fire at runtime (FireRecolorPack), full bright. */
        WINDY_FIRE(1, 31, 1.0f, 6.0f);

        boolean small() {
            return this == FIREFLY || this == BUBBLE;
        }

        boolean fullBright() {
            return this == FIREFLY || this == OWN_FIRE || this == WINDY_FIRE;
        }

        final int variants, frames;
        final float aspect, baseLength;

        Style(int variants, int frames, float aspect, float baseLength) {
            this.variants = variants;
            this.frames = frames;
            this.aspect = aspect;
            this.baseLength = baseLength;
        }
    }

    private static int live;

    private final SpriteSet sprites;
    private final Style style;
    private final int variant;
    private final float maxAlpha;
    /** Fixed half-axes of the quad: A along the wind (length), B across (height, toward the sky). */
    private float ax, ay, az, bx, by, bz;
    private final float half, halfH, speed, clearance;
    /** Plane normal chosen at birth (toward the camera then), kept to re-orient smoothly. */
    private final Vector3f n0 = new Vector3f();
    private final double dirX, dirZ;
    private boolean counted = true;
    /** Cached light (see {@link #getLightColor}) and terrain sampling state for {@link #steer}. */
    private int light;
    private int sampleAge = Integer.MIN_VALUE / 2, groundAhead;
    private double sampleX, sampleZ;
    private boolean skyOpen;

    protected WindStreakParticle(ClientLevel level, double x, double y, double z, double vx, double vy, double vz,
                                 SpriteSet sprites, Style style) {
        super(level, x, y, z);
        this.sprites = sprites;
        this.style = style;
        this.xd = vx;
        this.yd = vy;
        this.zd = vz;
        double speed = Math.sqrt(vx * vx + vy * vy + vz * vz);
        boolean gust = speed > 0.3;
        this.variant = random.nextInt(style.variants);
        // Slow, Windy-like animation: ambient streaks live 5.5-7.5 s, gusts 2.5-3 s.
        this.lifetime = gust ? 50 + random.nextInt(12) : 110 + random.nextInt(40);
        boolean firefly = style.small();
        float length = firefly ? style.baseLength + random.nextFloat() * 0.12f
                : style.baseLength * (gust ? 0.8f : 1f) + random.nextFloat() * 2.0f;
        if (!firefly && !level.dimensionType().hasCeiling() && !level.canSeeSky(net.minecraft.core.BlockPos.containing(x, y, z))) length *= 0.45f; // smaller in caves (not under the Nether's roof)
        if (firefly) this.lifetime = 90 + random.nextInt(50);
        this.speed = (float) speed;
        this.clearance = 2.0f + random.nextFloat() * 4.0f;
        double h = Math.sqrt(vx * vx + vz * vz);
        this.dirX = h > 1.0E-6 ? vx / h : 1;
        this.dirZ = h > 1.0E-6 ? vz / h : 0;
        this.maxAlpha = (float) (ClientConfig.OPACITY.get() * (0.8 + random.nextFloat() * 0.2));
        this.hasPhysics = false;
        this.gravity = 0;
        this.friction = 1.0f;
        this.alpha = 0;

        // --- Fixed plane, chosen once ---
        Vector3f a = new Vector3f((float) vx, (float) vy, (float) vz);
        if (a.lengthSquared() < 1.0E-8f) a.set(1, 0, 0);
        a.normalize();
        Vec3 cam = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        Vector3f toCam = new Vector3f((float) (cam.x - x), (float) (cam.y - y), (float) (cam.z - z));
        if (toCam.lengthSquared() < 1.0E-6f) toCam.set(0, 1, 0);
        toCam.normalize();
        // Plane normal: the part of the view ray perpendicular to the wind.
        Vector3f n = new Vector3f(a).mul(-a.dot(toCam)).add(toCam);
        if (n.lengthSquared() < 0.04f) n.set(-a.z, 0, a.x); // looking straight along the wind: stand the streak up
        n.normalize();
        this.n0.set(n);
        this.half = length * 0.5f;
        this.halfH = half * style.aspect;
        orient();

        if (style.small() && pendingTrail != null) initTrail();
        if (WindGuide.dark && !style.small()) setColor(0.12f, 0.08f, 0.14f); // divination: black wind, a hint of violet
        updateSprite();
        light = computeLight();
        live++;
    }

    public static int live() {
        return live;
    }

    /** The particle engine drops every particle on world / dimension change without calling remove(). */
    static void resetCount() {
        live = 0;
    }

    // ---- Firefly beam (Monster Hunter-like): parametric flow along the smoothed cave path ----
    private static Vec3[] pendingTrail;
    private static double pendingS, pendingSpeed;

    /** Hand-off before level.addParticle (same thread, synchronous): the next firefly follows this trail. */
    static void nextTrail(Vec3[] trail, double s, double speed) {
        pendingTrail = trail;
        pendingS = s;
        pendingSpeed = speed;
    }

    private Vec3[] trail;
    private double s, sp, rad, ang, ang0, angSpeed;

    private void initTrail() {
        trail = pendingTrail;
        s = pendingS;
        sp = pendingSpeed * (0.85 + random.nextDouble() * 0.3);
        // Sparse around the line: most close to it, some further out (a wide, soft beam).
        rad = Math.min(1.0, 0.3 + Math.abs(random.nextGaussian()) * 0.35); // a loose cylinder around the path
        ang = random.nextDouble() * Math.PI * 2;
        ang0 = ang;
        angSpeed = (0.015 + random.nextDouble() * 0.03) * (random.nextBoolean() ? 1 : -1);
        lifetime = (int) Math.max(40, Math.min(220, (trail.length - 1.5 - s) / sp));
    }

    /** Scratch points for the trail maths (client thread only): no Vec3 garbage per tick. */
    private static final double[] P = new double[3], PA = new double[3], PB = new double[3];

    private static void point(Vec3[] t, double s, double[] out) { // Catmull-Rom through the path points: smooth curve
        int i = Mth.clamp((int) Math.floor(s), 0, t.length - 2);
        double f = s - i;
        Vec3 p0 = t[Math.max(0, i - 1)], p1 = t[i], p2 = t[i + 1], p3 = t[Math.min(t.length - 1, i + 2)];
        double f2 = f * f, f3 = f2 * f;
        out[0] = 0.5 * (2 * p1.x + (-p0.x + p2.x) * f + (2 * p0.x - 5 * p1.x + 4 * p2.x - p3.x) * f2 + (-p0.x + 3 * p1.x - 3 * p2.x + p3.x) * f3);
        out[1] = 0.5 * (2 * p1.y + (-p0.y + p2.y) * f + (2 * p0.y - 5 * p1.y + 4 * p2.y - p3.y) * f2 + (-p0.y + 3 * p1.y - 3 * p2.y + p3.y) * f3);
        out[2] = 0.5 * (2 * p1.z + (-p0.z + p2.z) * f + (2 * p0.z - 5 * p1.z + 4 * p2.z - p3.z) * f2 + (-p0.z + 3 * p1.z - 3 * p2.z + p3.z) * f3);
    }

    private void trailTick() {
        xo = x; yo = y; zo = z;
        double max = trail.length - 1.001;
        if (age++ >= lifetime || s >= max) { remove(); return; }
        if (style == Style.BUBBLE && lifetime - age > 10 && !level.getFluidState(PROBE.set(x, y, z)).is(net.minecraft.tags.FluidTags.WATER)) {
            lifetime = age + 10; // out of the water: pop
        }
        if (!WindGuide.visible()) lifetime = Math.min(lifetime, age + 10);
        s = Math.min(max, s + sp);
        point(trail, s, P);
        point(trail, Math.min(max, s + 0.5), PA);
        point(trail, Math.max(0, s - 0.5), PB);
        // Frame around the curve: tangent, u = tangent x up (horizontal), v = u x tangent.
        double tx = PA[0] - PB[0], ty = PA[1] - PB[1], tz = PA[2] - PB[2];
        double tl = tx * tx + ty * ty + tz * tz;
        if (tl < 1.0E-6) { tx = 1; ty = 0; tz = 0; tl = 1; }
        tl = Math.sqrt(tl);
        tx /= tl; ty /= tl; tz /= tl;
        double ux = -tz, uz = tx, ul = ux * ux + uz * uz;
        if (ul < 1.0E-4) { ux = 1; uz = 0; ul = 1; }
        ul = Math.sqrt(ul);
        ux /= ul; uz /= ul;
        double vx = -uz * ty, vy = uz * tx - ux * tz, vz = ux * ty;
        double vl = Math.sqrt(vx * vx + vy * vy + vz * vz);
        if (vl < 1.0E-5) { vx = vy = vz = 0; } else { vx /= vl; vy /= vl; vz /= vl; }
        ang += angSpeed;
        double c = Math.cos(ang) * rad, sn = Math.sin(ang) * rad;
        double br = 1 + 0.18 * Math.sin(age * 0.09 + ang0); // the beam breathes a little on its sides
        setPos(P[0] + (ux * c + vx * sn) * br, P[1] + vy * sn * br, P[2] + (uz * c + vz * sn) * br); // round beam (cylinder), floating
        float fade = (float) Math.min(1, Math.min(age / 10.0, Math.min((max - s) / 3.0, (lifetime - age) / 10.0)));
        alpha = maxAlpha * Math.max(0, fade);
        updateSprite();
    }

    private static final net.minecraft.core.BlockPos.MutableBlockPos PROBE = new net.minecraft.core.BlockPos.MutableBlockPos();

    /**
     * Steering, once per tick: follow the cave path when there is one, else keep "clearance"
     * blocks above the terrain read a few blocks AHEAD (so it rises before a hill, and water counts
     * as ground), then dodge any block or fluid right in front (up first, then sideways).
     */
    private void steer() {
        double tx = dirX * speed, ty = 0, tz = dirZ * speed;
        if (style == Style.FIREFLY) { // erratic little flight around the path
            tx += (random.nextDouble() - 0.5) * speed * 1.2;
            tz += (random.nextDouble() - 0.5) * speed * 1.2;
            ty += (random.nextDouble() - 0.5) * speed * 0.8;
        }
        long here = net.minecraft.core.BlockPos.asLong(Mth.floor(x), Mth.floor(y), Mth.floor(z));
        long next = WindField.nextKey(here);
        if (next != Long.MIN_VALUE) {
            double nx = net.minecraft.core.BlockPos.getX(next) + 0.5 - x, ny = net.minecraft.core.BlockPos.getY(next) + 0.5 - y,
                    nz = net.minecraft.core.BlockPos.getZ(next) + 0.5 - z;
            double l = Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (l > 1.0E-4) { tx = nx / l * speed; ty = ny / l * speed; tz = nz / l * speed; }
        } else {
            // Sky and terrain read every 4 ticks, or as soon as the streak has moved 1 block (fast gusts):
            // the terrain is read 6 blocks ahead, so this never lets it hit a hill.
            double mx = x - sampleX, mz = z - sampleZ;
            if (age - sampleAge >= 4 || mx * mx + mz * mz > 1) {
                sampleAge = age;
                sampleX = x;
                sampleZ = z;
                skyOpen = level.canSeeSky(PROBE.set(here));
                if (skyOpen) groundAhead = Math.max(WindField.ground(level, x, z), WindField.ground(level, x + dirX * 6, z + dirZ * 6));
            }
            if (skyOpen) ty = Mth.clamp((groundAhead + clearance - y) * 0.05, -0.06, 0.1);
        }
        // Obstacle right ahead: try up, then 45/90 degrees left and right (no array garbage).
        if (!free(tx, ty, tz)) {
            double a = tx, b = ty, c = tz;
            if (free(a, b + speed, c)) { ty = b + speed; }
            else if (free(a - c, b, c + a)) { tx = a - c; tz = c + a; }
            else if (free(a + c, b, c - a)) { tx = a + c; tz = c - a; }
            else if (free(-c, b, a)) { tx = -c; tz = a; }
            else if (free(c, b, -a)) { tx = c; tz = -a; }
            else if (free(0, speed, 0)) { tx = 0; ty = speed; tz = 0; }
            else { tx = a * 0.2; ty = 0.02; tz = c * 0.2; lifetime = Math.min(lifetime, age + 12); } // stuck: fade out
        }
        xd += (tx - xd) * 0.15;
        yd += (ty - yd) * 0.15;
        zd += (tz - zd) * 0.15;
        if ((age & 3) == 0) orient(); // re-orient every 4 ticks: smooth and cheap
    }

    private boolean free(double vx, double vy, double vz) {
        double l = Math.sqrt(vx * vx + vy * vy + vz * vz);
        if (l < 1.0E-5) return true;
        PROBE.set(x + vx / l * 1.5, y + vy / l * 1.5, z + vz / l * 1.5);
        return WindField.passable(level, PROBE);
    }

    /** Quad axes from the current velocity and the birth normal: A along the wind, B toward the sky. */
    private static final Vector3f TA = new Vector3f(), TN = new Vector3f(), TB = new Vector3f(); // scratch, client thread only

    private void orient() {
        Vector3f a = TA.set((float) xd, (float) yd, (float) zd);
        if (a.lengthSquared() < 1.0E-8f) return;
        a.normalize();
        float d = a.dot(n0);
        Vector3f n = TN.set(a).mul(-d).add(n0);
        if (n.lengthSquared() < 0.04f) n.set(-a.z, 0, a.x);
        n.normalize();
        Vector3f b = TB.set(a).cross(n).normalize();
        if (b.y < 0) b.negate();
        ax = a.x * half; ay = a.y * half; az = a.z * half;
        bx = b.x * halfH; by = b.y * halfH; bz = b.z * halfH;
    }

    private void updateSprite() {
        if (style == Style.BUBBLE) { // plain bubble, then the vanilla pop during the last 10 ticks
            int left = lifetime - age;
            setSprite(sprites.get(left > 10 ? 0 : Mth.clamp(1 + (10 - left) / 2, 1, 5), style.frames - 1));
            return;
        }
        if (style == Style.FIREFLY) { // pulse in a loop, each firefly at its own rhythm
            setSprite(sprites.get((age / 3 + variantPhase()) % style.frames, style.frames - 1));
            return;
        }
        int frame = Math.min(style.frames - 1, age * style.frames / Math.max(1, lifetime));
        int total = style.variants * style.frames;
        setSprite(sprites.get(variant * style.frames + frame, total - 1));
    }

    @Override
    public void tick() {
        long t0 = Perf.ON ? System.nanoTime() : 0;
        tickInner();
        if (!removed) light = computeLight(); // once per tick: vanilla reads it at the current position anyway
        if (Perf.ON) Perf.particle(System.nanoTime() - t0);
    }

    private void tickInner() {
        if (trail != null) { trailTick(); return; }
        super.tick();
        if (removed) return;
        steer();
        if (!WindGuide.visible()) lifetime = Math.min(lifetime, age + 10); // compass put away: fade out quickly
        float t = (float) age / lifetime;
        // The sprite draws and erases the line itself: only soften the very first and last ticks.
        alpha = maxAlpha * Math.min(1f, Math.min(t / 0.06f, (1f - t) / 0.08f));
        updateSprite();
    }

    @Override
    public void remove() {
        super.remove();
        if (counted) {
            counted = false;
            live--;
        }
    }

    @Override
    public void render(VertexConsumer buffer, Camera camera, float partialTicks) {
        Vec3 cam = camera.getPosition();
        float px = (float) (Mth.lerp(partialTicks, xo, x) - cam.x());
        float py = (float) (Mth.lerp(partialTicks, yo, y) - cam.y());
        float pz = (float) (Mth.lerp(partialTicks, zo, z) - cam.z());
        if (style.small()) { renderBillboard(buffer, camera, px, py, pz, partialTicks); return; }
        float u0 = getU0(), u1 = getU1(), v0 = getV0(), v1 = getV1();
        int light = getLightColor(partialTicks);
        // Front face.
        vertex(buffer, px - ax - bx, py - ay - by, pz - az - bz, u0, v1, light);
        vertex(buffer, px + ax - bx, py + ay - by, pz + az - bz, u1, v1, light);
        vertex(buffer, px + ax + bx, py + ay + by, pz + az + bz, u1, v0, light);
        vertex(buffer, px - ax + bx, py - ay + by, pz - az + bz, u0, v0, light);
        // Back face (reverse winding), so the streak is visible from both sides.
        vertex(buffer, px - ax + bx, py - ay + by, pz - az + bz, u0, v0, light);
        vertex(buffer, px + ax + bx, py + ay + by, pz + az + bz, u1, v0, light);
        vertex(buffer, px + ax - bx, py + ay - by, pz + az - bz, u1, v1, light);
        vertex(buffer, px - ax - bx, py - ay - by, pz - az - bz, u0, v1, light);
    }


    private int variantPhase() {
        return (int) (phaseSeed * 8);
    }

    private final float phaseSeed = random.nextFloat();

    /** Fireflies glow: full brightness whatever the light level. */
    @Override
    protected int getLightColor(float partialTick) {
        return light; // cached each tick: the vanilla value ignores partialTick (current block position)
    }

    private int computeLight() {
        return style.fullBright() ? 0xF000F0 : super.getLightColor(0);
    }

    private void renderBillboard(VertexConsumer buffer, Camera camera, float px, float py, float pz, float partialTicks) {
        Vector3f l = camera.getLeftVector(), u = camera.getUpVector();
        float s = half; // radius
        float rx = -l.x() * s, ry = -l.y() * s, rz = -l.z() * s, ux = u.x() * s, uy = u.y() * s, uz = u.z() * s;
        float u0 = getU0(), u1 = getU1(), v0 = getV0(), v1 = getV1();
        int light = getLightColor(partialTicks);
        vertex(buffer, px - rx - ux, py - ry - uy, pz - rz - uz, u0, v1, light);
        vertex(buffer, px + rx - ux, py + ry - uy, pz + rz - uz, u1, v1, light);
        vertex(buffer, px + rx + ux, py + ry + uy, pz + rz + uz, u1, v0, light);
        vertex(buffer, px - rx + ux, py - ry + uy, pz - rz + uz, u0, v0, light);
    }

    private void vertex(VertexConsumer b, float x, float y, float z, float u, float v, int light) {
        b.addVertex(x, y, z).setUv(u, v).setColor(rCol, gCol, bCol, alpha).setLight(light);
    }

    /**
     * Frustum culling box (NeoForge, also used by Sodium/Embeddium): the default box is tiny, so a
     * 5-7 block streak would pop out as soon as its centre leaves the screen. Grow it to the quad.
     */
    @Override
    public net.minecraft.world.phys.AABB getRenderBoundingBox(float partialTicks) {
        float r = Math.max(Math.abs(ax) + Math.abs(bx), Math.max(Math.abs(ay) + Math.abs(by), Math.abs(az) + Math.abs(bz)));
        return getBoundingBox().inflate(r);
    }

    @Override
    public ParticleRenderType getRenderType() {
        return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
    }

    public record Provider(SpriteSet sprites, Style style) implements ParticleProvider<SimpleParticleType> {
        @Override
        public @Nullable Particle createParticle(SimpleParticleType type, ClientLevel level, double x, double y, double z,
                                                 double vx, double vy, double vz) {
            return new WindStreakParticle(level, x, y, z, vx, vy, vz, sprites, style);
        }
    }
}
