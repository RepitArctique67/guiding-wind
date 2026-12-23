package com.repit.guidingwind.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.repit.guidingwind.client.wind.WindDef;
import com.repit.guidingwind.client.wind.WindPacks;
import java.util.Locale;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.*;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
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
    /** Who looks at the streaks being made: null for the player, set by the workshop's window for its own. */
    public static @Nullable Vec3 viewer;

    private final SpriteSet sprites;
    private final Style style;
    /** This style's wind pack (its settings multiply the built-in look; the built-in packs change nothing). */
    private final WindDef def;

    private final int variant;
    private final float maxAlpha;
    /** Fixed half-axes of the quad: A along the wind (length), B across (height, toward the sky). */
    private float ax, ay, az, bx, by, bz;

    private final float half, halfH;
    /** Plane normal chosen at birth (toward the camera then), kept to re-orient smoothly. */
    private final Vector3f n0 = new Vector3f();

    private final WindSteer steer;
    private boolean counted = true;
    /** Cached light (see {@link #getLightColor}). */
    private int light;

    protected WindStreakParticle(
            ClientLevel level,
            double x,
            double y,
            double z,
            double vx,
            double vy,
            double vz,
            SpriteSet sprites,
            Style style) {
        super(level, x, y, z);
        this.sprites = sprites;
        this.style = style;
        this.def = WindPacks.of(style.name().toLowerCase(Locale.ROOT));
        vx *= def.speed(); // the pack's speed
        vy *= def.speed();
        vz *= def.speed();
        this.xd = vx;
        this.yd = vy;
        this.zd = vz;
        double speed = Math.sqrt(vx * vx + vy * vy + vz * vz);
        this.variant = random.nextInt(style.variants);
        // Slow, Windy-like animation: ambient streaks live 5.5-7.5 s, gusts 2.5-3 s.
        this.lifetime = WindSteer.life(speed, random);
        float length = drawLength(speed > 0.3);
        if (style.small()) this.lifetime = 90 + random.nextInt(50);
        this.lifetime = (int) Math.max(1, Math.round(lifetime * def.lifetime()));
        length *= (float) def.length();
        this.steer = new WindSteer(level, x, y, z, vx, vy, vz, random).raise(def.height());
        this.maxAlpha =
                (float) Math.min(1, ClientConfig.OPACITY.get() * (0.8 + random.nextFloat() * 0.2) * def.opacity());
        this.hasPhysics = false;
        this.gravity = 0;
        this.friction = 1.0f;
        this.alpha = 0;

        this.n0.set(towardCamera());
        this.half = length * 0.5f;
        this.halfH = half * style.aspect;
        orient();

        if (style.small() && pendingTrail != null) initTrail();
        tint();
        updateSprite();
        light = computeLight();
        live++;
    }

    private float drawLength(boolean gust) {
        if (style.small()) return style.baseLength + random.nextFloat() * 0.12f;
        float length = style.baseLength * (gust ? 0.8f : 1f) + random.nextFloat() * 2.0f;
        if (!level.dimensionType().hasCeiling() && !level.canSeeSky(BlockPos.containing(x, y, z)))
            length *= 0.45f; // smaller in caves (not under the Nether's roof)
        return length;
    }

    /** The side the streak shows, chosen once at birth: the part of the view ray perpendicular to the wind. */
    private Vector3f towardCamera() {
        Vector3f along = new Vector3f((float) xd, (float) yd, (float) zd);
        if (along.lengthSquared() < 1.0E-8f) along.set(1, 0, 0);
        along.normalize();
        Vec3 cam = viewer != null
                ? viewer
                : Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        Vector3f toCam = new Vector3f((float) (cam.x - x), (float) (cam.y - y), (float) (cam.z - z));
        if (toCam.lengthSquared() < 1.0E-6f) toCam.set(0, 1, 0);
        toCam.normalize();
        Vector3f normal = new Vector3f(along).mul(-along.dot(toCam)).add(toCam);
        // looking straight along the wind: stand the streak up
        if (normal.lengthSquared() < 0.04f) normal.set(-along.z, 0, along.x);
        return normal.normalize();
    }

    private void tint() {
        if (WindGuide.dark && !style.small()) setColor(0.12f, 0.08f, 0.14f); // divination: black wind, a hint of violet
        else if (def.tint() != WindDef.NO_TINT)
            setColor((def.tint() >> 16 & 255) / 255f, (def.tint() >> 8 & 255) / 255f, (def.tint() & 255) / 255f);
    }

    public static int live() {
        return live;
    }

    /** One more (or one less) thing carried by the wind: they all share the maxStreaks cap. */
    public static void count(int n) {
        live += n;
    }

    /** The particle engine drops every particle on world / dimension change without calling remove(). */
    public static void resetCount() {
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

    /** How far it may be from the line (1: all of its own distance). */
    private double room = 0.5;

    /** The part of this distance from the line that stays in the open, leaving a little air before the wall. */
    private double reach(double[] from, double x, double y, double z) {
        for (int i = 1; i <= 5; i++) {
            double f = i / 4.0; // one step beyond: the little air
            if (!WindField.open(level, from[0] + x * f, from[1] + y * f, from[2] + z * f))
                return Math.max(0, (i - 2) / 4.0);
        }
        return 1;
    }

    /** Scratch points for the trail maths (client thread only): no Vec3 garbage per tick. */
    private static final double[] P = new double[3], PA = new double[3], PB = new double[3];

    static void point(Vec3[] trail, double place, double[] out) { // Catmull-Rom through the path points: smooth curve
        int i = Mth.clamp((int) Math.floor(place), 0, trail.length - 2);
        double fraction = place - i;
        Vec3 p0 = trail[Math.max(0, i - 1)],
                p1 = trail[i],
                p2 = trail[i + 1],
                p3 = trail[Math.min(trail.length - 1, i + 2)];
        double f2 = fraction * fraction, f3 = f2 * fraction;
        out[0] = 0.5
                * (2 * p1.x
                        + (-p0.x + p2.x) * fraction
                        + (2 * p0.x - 5 * p1.x + 4 * p2.x - p3.x) * f2
                        + (-p0.x + 3 * p1.x - 3 * p2.x + p3.x) * f3);
        out[1] = 0.5
                * (2 * p1.y
                        + (-p0.y + p2.y) * fraction
                        + (2 * p0.y - 5 * p1.y + 4 * p2.y - p3.y) * f2
                        + (-p0.y + 3 * p1.y - 3 * p2.y + p3.y) * f3);
        out[2] = 0.5
                * (2 * p1.z
                        + (-p0.z + p2.z) * fraction
                        + (2 * p0.z - 5 * p1.z + 4 * p2.z - p3.z) * f2
                        + (-p0.z + 3 * p1.z - 3 * p2.z + p3.z) * f3);
    }

    /** Across the trail, at the place of the last {@link #frame}: U horizontal, V toward the top. Scratch too. */
    private static final double[] U = new double[3], V = new double[3];

    /** The two directions across the trail between these points: U = tangent x up, V = U x tangent. */
    private static void frame(double[] ahead, double[] behind) {
        double tx = ahead[0] - behind[0], ty = ahead[1] - behind[1], tz = ahead[2] - behind[2];
        double tl = tx * tx + ty * ty + tz * tz;
        if (tl < 1.0E-6) {
            tx = 1;
            ty = 0;
            tz = 0;
            tl = 1;
        }
        tl = Math.sqrt(tl);
        tx /= tl;
        ty /= tl;
        tz /= tl;
        double ux = -tz, uz = tx, ul = ux * ux + uz * uz;
        if (ul < 1.0E-4) {
            ux = 1;
            uz = 0;
            ul = 1;
        }
        ul = Math.sqrt(ul);
        ux /= ul;
        uz /= ul;
        double vx = -uz * ty, vy = uz * tx - ux * tz, vz = ux * ty;
        double vl = Math.sqrt(vx * vx + vy * vy + vz * vz);
        boolean flat = vl < 1.0E-5;
        U[0] = ux;
        U[2] = uz;
        V[0] = flat ? 0 : vx / vl;
        V[1] = flat ? 0 : vy / vl;
        V[2] = flat ? 0 : vz / vl;
    }

    private void trailTick() {
        xo = x;
        yo = y;
        zo = z;
        double max = trail.length - 1.001;
        if (age++ >= lifetime || s >= max) {
            remove();
            return;
        }
        if (style == Style.BUBBLE
                && lifetime - age > 10
                && !level.getFluidState(PROBE.set(x, y, z)).is(FluidTags.WATER)) {
            lifetime = age + 10; // out of the water: pop
        }
        if (!WindGuide.visible()) lifetime = Math.min(lifetime, age + 10);
        s = Math.min(max, s + sp);
        point(trail, s, P);
        point(trail, Math.min(max, s + 0.5), PA);
        point(trail, Math.max(0, s - 0.5), PB);
        frame(PA, PB);
        ang += angSpeed;
        double cos = Math.cos(ang) * rad, sn = Math.sin(ang) * rad;
        double br = 1 + 0.18 * Math.sin(age * 0.09 + ang0); // the beam breathes a little on its sides
        // round beam (cylinder), floating
        double ox = (U[0] * cos + V[0] * sn) * br, oy = V[1] * sn * br, oz = (U[2] * cos + V[2] * sn) * br;
        // A narrow place: the beam tightens before it, then opens again gently; nothing ever goes into a wall.
        point(trail, Math.min(max, s + 1), PA);
        double can = Math.min(reach(P, ox, oy, oz), reach(PA, ox, oy, oz));
        room += Mth.clamp(can - room, -0.12, 0.04);
        double now = Math.min(room, reach(P, ox, oy, oz));
        setPos(P[0] + ox * now, P[1] + oy * now, P[2] + oz * now);
        float fade = (float) Math.min(1, Math.min(age / 10.0, Math.min((max - s) / 3.0, (lifetime - age) / 10.0)));
        alpha = maxAlpha * Math.max(0, fade);
        updateSprite();
    }

    private static final BlockPos.MutableBlockPos PROBE = new BlockPos.MutableBlockPos();

    /** The shared wind movement ({@link WindSteer}), once per tick. */
    private void steer() {
        if (!steer.step(level, x, y, z, age, style == Style.FIREFLY ? random : null))
            lifetime = Math.min(lifetime, age + 12); // stuck: fade out
        xd = steer.xd;
        yd = steer.yd;
        zd = steer.zd;
        if ((age & 3) == 0) orient(); // re-orient every 4 ticks: smooth and cheap
    }

    /** Quad axes from the current velocity and the birth normal: A along the wind, B toward the sky. */
    // scratch, client thread only
    private static final Vector3f TA = new Vector3f(), TN = new Vector3f(), TB = new Vector3f();

    private void orient() {
        Vector3f along = TA.set((float) xd, (float) yd, (float) zd);
        if (along.lengthSquared() < 1.0E-8f) return;
        along.normalize();
        float d = along.dot(n0);
        Vector3f normal = TN.set(along).mul(-d).add(n0);
        if (normal.lengthSquared() < 0.04f) normal.set(-along.z, 0, along.x);
        normal.normalize();
        Vector3f b = TB.set(along).cross(normal).normalize();
        if (b.y < 0) b.negate();
        ax = along.x * half;
        ay = along.y * half;
        az = along.z * half;
        bx = b.x * halfH;
        by = b.y * halfH;
        bz = b.z * halfH;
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
        if (trail != null) {
            trailTick();
            return;
        }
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
        if (style.small()) {
            renderBillboard(buffer, camera, px, py, pz, partialTicks);
            return;
        }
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
        if (def.light() >= 15) return LightTexture.FULL_BRIGHT; // glows in the dark (fireflies, embers)
        int own = super.getLightColor(0);
        return def.light() > 0 ? Math.max(own & 0xFFFF, def.light() << 4) | (own & 0xFFFF0000) : own;
    }

    private void renderBillboard(
            VertexConsumer buffer, Camera camera, float px, float py, float pz, float partialTicks) {
        Vector3f left = camera.getLeftVector(), up = camera.getUpVector();
        float s = half; // radius
        float rx = -left.x() * s,
                ry = -left.y() * s,
                rz = -left.z() * s,
                ux = up.x() * s,
                uy = up.y() * s,
                uz = up.z() * s;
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
    public AABB getRenderBoundingBox(float partialTicks) {
        float r = Math.max(
                Math.abs(ax) + Math.abs(bx), Math.max(Math.abs(ay) + Math.abs(by), Math.abs(az) + Math.abs(bz)));
        return getBoundingBox().inflate(r);
    }

    @Override
    public ParticleRenderType getRenderType() {
        return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
    }

    public record Provider(SpriteSet sprites, Style style) implements ParticleProvider<SimpleParticleType> {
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
            return new WindStreakParticle(level, x, y, z, vx, vy, vz, sprites, style);
        }
    }
}
