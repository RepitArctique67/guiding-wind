package com.repit.guidingwind.client.wind;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.repit.guidingwind.client.WindStreakParticle;
import com.repit.guidingwind.mixin.ParticleAccess;
import it.unimi.dsi.fastutil.floats.FloatArrayList;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * The player's mix in the workshop's window: the real particles, built by their own mod's code, animated and drawn by it
 * (so any provider and any kind of drawing works), never added to the world. Their quads are caught, moved onto the
 * little patch, and small ones enlarged to be seen.
 */
final class PreviewParticles {
    private static final class Slot {
        final String entry;
        Particle p;
        int age, life;
        float extent; // the widest it has been, in blocks
        boolean drew, playing;
        int resume; // an age to start from, without fading in again

        Slot(String entry) {
            this.entry = entry;
        }
    }

    private static final class View extends Camera {
        /** The viewer's camera as the turned scene sees it: yaw, pitch and all that particles may read. */
        void aim(Vec3 at, float angle) {
            setPosition(at);
            setRotation(180 + (float) Math.toDegrees(angle), (float) Math.toDegrees(WindPreview3D.TILT));
        }
    }

    /** Keeps the place, image and colour of each corner. */
    private static final class Catch implements VertexConsumer {
        final FloatArrayList v = new FloatArrayList(); // x, y, z, u, v, r, g, b, a

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            v.add(x);
            v.add(y);
            v.add(z);
            v.add(0);
            v.add(0);
            v.add(255);
            v.add(255);
            v.add(255);
            v.add(255);
            return this;
        }

        @Override
        public VertexConsumer setUv(float a, float b) {
            int i = v.size() - 6;
            v.set(i, a);
            v.set(i + 1, b);
            return this;
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            int i = v.size() - 4;
            v.set(i, r);
            v.set(i + 1, g);
            v.set(i + 2, b);
            v.set(i + 3, a);
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            return this;
        }
    }

    /** What is shown of one mix; several may be on the same page. */
    private static final class Box {
        final List<Slot> slots = new ArrayList<>();
        List<String> mix = List.of();
        Vec3 origin = Vec3.ZERO;
        long lastTick;
    }

    private static final Map<String, Box> BOXES = new HashMap<>();
    private static List<Slot> SLOTS = new ArrayList<>();
    private static List<String> mix = List.of();
    private static Vec3 origin = Vec3.ZERO;
    private static long lastTick;
    private static final View VIEW = new View();

    /** The window closed. */
    static void clear() {
        for (Box b : BOXES.values()) {
            SLOTS = b.slots;
            drop();
        }
        BOXES.clear();
    }

    private static void drop() {
        SLOTS.forEach(s -> {
            if (s.p != null) s.p.remove();
        });
        SLOTS.clear();
    }

    /** Draws the mix of this wind; returns what to tell the player, or null. {@code pace}: blocks travelled so far. */
    static Component draw(String style, Matrix4f m, float angle, Vector3f eye, WindDef d, double t, double pace) {
        var mc = Minecraft.getInstance();
        if (d.particles().isEmpty()) return Component.translatable("screen.guidingwind.workshop.preview.empty");
        if (mc.level == null || mc.player == null)
            return Component.translatable("screen.guidingwind.workshop.preview.world");
        Box box = BOXES.computeIfAbsent(style, k -> new Box());
        SLOTS = box.slots;
        mix = box.mix;
        origin = box.origin;
        lastTick = box.lastTick;
        if (!mix.equals(d.particles())) {
            if (mix.size() != d.particles().size()) drop();
            else
                for (int i = 0; i < SLOTS.size(); i++) { // other settings: rebuilt on the spot, where they were
                    Slot old = SLOTS.get(i);
                    String e = d.particles().get(i % mix.size());
                    if (old.entry.equals(e)) continue;
                    if (old.p != null) old.p.remove();
                    Slot s = new Slot(e);
                    s.resume = Math.max(6, old.age);
                    SLOTS.set(i, s);
                }
            mix = d.particles();
        }
        if (SLOTS.isEmpty()) origin = mc.player.getEyePosition();
        int n = (int) Mth.clamp(Math.round(8 * d.density()), mix.size(), Math.max(40, mix.size()));
        while (SLOTS.size() > n) {
            var s = SLOTS.removeLast();
            if (s.p != null) s.p.remove();
        }
        while (SLOTS.size() < n) SLOTS.add(new Slot(mix.get(SLOTS.size() % mix.size())));
        long now = (long) (t * 20);
        int ticks = (int) Mth.clamp(now - lastTick, 0, 4);
        box.lastTick = now;
        box.mix = mix;
        box.origin = origin;
        VIEW.aim(origin, angle);
        Map<ParticleRenderType, FloatArrayList> byType = new LinkedHashMap<>();
        float pt = (float) (t * 20 - now);
        for (int i = 0; i < n; i++) {
            Slot s = SLOTS.get(i);
            float span = 8,
                    x = (float) Mth.positiveModulo(pace + i * span * 0.71, span) - 0.5f,
                    y = 2.9f + (i % 3) * 0.5f,
                    z = (float) (0.8 + (i * 2.17) % 5.4);
            double wx = origin.x + x, wy = origin.y + y, wz = origin.z + z;
            try {
                if (s.p == null || s.age >= s.life) {
                    if (s.p != null) {
                        s.p.remove();
                        if (!s.drew) WindParticles.hidden(s.entry, null);
                    }
                    WindStreakParticle.viewer = new Vec3(wx + eye.x * 20, wy + eye.y * 20, wz + eye.z * 20);
                    try {
                        s.p = WindParticles.make(s.entry, wx, wy, wz, 0.1 * Math.max(0.1, d.speed()), 0, 0);
                    } finally {
                        WindStreakParticle.viewer = null;
                    }
                    s.life = (int) Math.max(
                            10, 80 * d.lifetime() * (s.age == 0 ? 0.4 + 0.6 * (i * 0.618 % 1) : 1)); // not all at once
                    s.age = 0;
                    s.playing = true;
                    if (s.p == null) {
                        s.life = 20;
                        s.age = 1;
                        continue;
                    }
                    s.p.setLifetime(s.life + 2);
                    if (s.resume > 0) {
                        s.age = Math.min(s.resume, s.life - 1);
                        s.resume = 0;
                    }
                    ((ParticleAccess) s.p).guidingwind$physics(false);
                }
                for (int k = 0; k < ticks; k++) {
                    s.age++;
                    s.playing = s.playing && WindParticles.play(s.p, 0.1 * Math.max(0.1, d.speed()), 0, 0);
                }
                var a = (ParticleAccess) s.p;
                a.guidingwind$xo(wx);
                a.guidingwind$yo(wy);
                a.guidingwind$zo(wz);
                s.p.setPos(wx, wy, wz);
                var c = new Catch();
                s.p.render(c, VIEW, pt);
                int size = c.v.size() / 36 * 36; // whole quads only
                float far = 0;
                for (int q = 0; q < size; q += 9)
                    far = Math.max(
                            far,
                            Math.max(
                                    Math.abs(c.v.getFloat(q) - x),
                                    Math.max(Math.abs(c.v.getFloat(q + 1) - y), Math.abs(c.v.getFloat(q + 2) - z))));
                if (far > 0) s.drew = true;
                s.extent = Math.max(s.extent, far);
                if (s.extent <= 0) continue;
                // Small ones are enlarged to be seen, huge ones kept inside the window; then the size setting.
                float zoom = (float)
                        ((s.extent < 0.35f ? Math.min(4, 0.35f / s.extent) : s.extent > 2.5f ? 2.5f / s.extent : 1)
                                * d.length());
                float fade = (float) (Math.min(1, d.opacity())
                        * Mth.clamp(Math.min(x + 0.5, 7.5 - x) / 0.8, 0, 1)
                        * Math.min(1, Math.min((s.age + pt) / 6, (s.life - s.age) / 10f)));
                var out = byType.computeIfAbsent(WindRider.type(s.p), k -> new FloatArrayList());
                for (int q = 0; q < size; q += 9) {
                    out.add(x + (c.v.getFloat(q) - x) * zoom);
                    out.add(y + (c.v.getFloat(q + 1) - y) * zoom);
                    out.add(z + (c.v.getFloat(q + 2) - z) * zoom);
                    out.add(c.v.getFloat(q + 3));
                    out.add(c.v.getFloat(q + 4));
                    for (int k = 0; k < 3; k++) out.add(c.v.getFloat(q + 5 + k) * (d.tint() >> 16 - 8 * k & 255) / 255);
                    out.add(c.v.getFloat(q + 8) * Math.max(0, fade));
                }
            } catch (RuntimeException e) { // a particle that only works in the world
                WindParticles.hidden(s.entry, e);
                s.p = null;
            }
        }
        mc.gameRenderer.lightTexture().turnOnLightLayer();
        FogRenderer.setupNoFog();
        byType.forEach((type, v) -> {
            try {
                RenderSystem.setShader(GameRenderer::getParticleShader);
                var b = type.begin(Tesselator.getInstance(), mc.getTextureManager());
                if (b == null) return; // draws by itself, not here
                for (int q = 0; q < v.size(); q += 9)
                    b.addVertex(m, v.getFloat(q), v.getFloat(q + 1), v.getFloat(q + 2))
                            .setUv(v.getFloat(q + 3), v.getFloat(q + 4))
                            .setColor((int) v.getFloat(q + 5), (int) v.getFloat(q + 6), (int) v.getFloat(q + 7), (int)
                                    v.getFloat(q + 8))
                            .setLight(0xF000F0);
                var mesh = b.build();
                if (mesh != null) BufferUploader.drawWithShader(mesh);
            } catch (RuntimeException e) {
                for (Slot s : SLOTS) if (s.p != null && WindRider.type(s.p) == type) WindParticles.hidden(s.entry, e);
            }
        });
        mc.gameRenderer.lightTexture().turnOffLightLayer();
        RenderSystem.depthMask(true);
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
        for (String e : mix) {
            Component why = WindParticles.problem(e);
            if (why != null) return why;
        }
        return null;
    }

    private PreviewParticles() {}
}
