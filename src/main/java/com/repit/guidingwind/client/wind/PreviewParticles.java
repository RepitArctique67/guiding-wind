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
import net.minecraft.client.renderer.LightTexture;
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
    static Component draw(
            String style, Matrix4f matrix, float angle, Vector3f eye, WindDef wind, double time, double pace) {
        var mc = Minecraft.getInstance();
        if (wind.particles().isEmpty()) return Component.translatable("screen.guidingwind.workshop.preview.empty");
        if (mc.level == null || mc.player == null)
            return Component.translatable("screen.guidingwind.workshop.preview.world");
        Box box = BOXES.computeIfAbsent(style, k -> new Box());
        SLOTS = box.slots;
        mix = box.mix;
        origin = box.origin;
        lastTick = box.lastTick;
        if (!mix.equals(wind.particles())) {
            if (mix.size() != wind.particles().size()) drop();
            else
                for (int i = 0; i < SLOTS.size(); i++) { // other settings: rebuilt on the spot, where they were
                    Slot old = SLOTS.get(i);
                    String e = wind.particles().get(i % mix.size());
                    if (old.entry.equals(e)) continue;
                    if (old.p != null) old.p.remove();
                    Slot s = new Slot(e);
                    s.resume = Math.max(6, old.age);
                    SLOTS.set(i, s);
                }
            mix = wind.particles();
        }
        if (SLOTS.isEmpty()) origin = mc.player.getEyePosition();
        int n = (int) Mth.clamp(Math.round(8 * wind.density()), mix.size(), Math.max(40, mix.size()));
        while (SLOTS.size() > n) {
            var s = SLOTS.removeLast();
            if (s.p != null) s.p.remove();
        }
        while (SLOTS.size() < n) SLOTS.add(new Slot(mix.get(SLOTS.size() % mix.size())));
        long now = (long) (time * 20);
        int ticks = (int) Mth.clamp(now - lastTick, 0, 4);
        box.lastTick = now;
        box.mix = mix;
        box.origin = origin;
        VIEW.aim(origin, angle);
        Map<ParticleRenderType, FloatArrayList> byType = new LinkedHashMap<>();
        float pt = (float) (time * 20 - now);
        for (int i = 0; i < n; i++) {
            Slot slot = SLOTS.get(i);
            float span = 8,
                    x = (float) Mth.positiveModulo(pace + i * span * 0.71, span) - 0.5f,
                    y = 2.9f + (i % 3) * 0.5f,
                    z = (float) (0.8 + (i * 2.17) % 5.4);
            double wx = origin.x + x, wy = origin.y + y, wz = origin.z + z;
            try {
                if (slot.p == null || slot.age >= slot.life) {
                    if (slot.p != null) {
                        slot.p.remove();
                        if (!slot.drew) WindParticles.hidden(slot.entry, null);
                    }
                    WindStreakParticle.viewer = new Vec3(wx + eye.x * 20, wy + eye.y * 20, wz + eye.z * 20);
                    try {
                        slot.p = WindParticles.make(slot.entry, wx, wy, wz, 0.1 * Math.max(0.1, wind.speed()), 0, 0);
                    } finally {
                        WindStreakParticle.viewer = null;
                    }
                    slot.life = (int) Math.max(
                            10,
                            80
                                    * wind.lifetime()
                                    * (slot.age == 0 ? 0.4 + 0.6 * (i * 0.618 % 1) : 1)); // not all at once
                    slot.age = 0;
                    slot.playing = true;
                    if (slot.p == null) {
                        slot.life = 20;
                        slot.age = 1;
                        continue;
                    }
                    slot.p.setLifetime(slot.life + 2);
                    if (slot.resume > 0) {
                        slot.age = Math.min(slot.resume, slot.life - 1);
                        slot.resume = 0;
                    }
                    ((ParticleAccess) slot.p).guidingwind$physics(false);
                }
                for (int k = 0; k < ticks; k++) {
                    slot.age++;
                    slot.playing = slot.playing && WindParticles.play(slot.p, 0.1 * Math.max(0.1, wind.speed()), 0, 0);
                }
                var access = (ParticleAccess) slot.p;
                access.guidingwind$xo(wx);
                access.guidingwind$yo(wy);
                access.guidingwind$zo(wz);
                slot.p.setPos(wx, wy, wz);
                var caught = new Catch();
                slot.p.render(caught, VIEW, pt);
                int size = caught.v.size() / 36 * 36; // whole quads only
                float far = 0;
                for (int q = 0; q < size; q += 9)
                    far = Math.max(
                            far,
                            Math.max(
                                    Math.abs(caught.v.getFloat(q) - x),
                                    Math.max(
                                            Math.abs(caught.v.getFloat(q + 1) - y),
                                            Math.abs(caught.v.getFloat(q + 2) - z))));
                if (far > 0) slot.drew = true;
                slot.extent = Math.max(slot.extent, far);
                if (slot.extent <= 0) continue;
                // Small ones are enlarged to be seen, huge ones kept inside the window; then the size setting.
                float zoom = (float) ((slot.extent < 0.35f
                                ? Math.min(4, 0.35f / slot.extent)
                                : slot.extent > 2.5f ? 2.5f / slot.extent : 1)
                        * wind.length());
                float fade = (float) (Math.min(1, wind.opacity())
                        * Mth.clamp(Math.min(x + 0.5, 7.5 - x) / 0.8, 0, 1)
                        * Math.min(1, Math.min((slot.age + pt) / 6, (slot.life - slot.age) / 10f)));
                var out = byType.computeIfAbsent(WindRider.type(slot.p), k -> new FloatArrayList());
                for (int q = 0; q < size; q += 9) {
                    out.add(x + (caught.v.getFloat(q) - x) * zoom);
                    out.add(y + (caught.v.getFloat(q + 1) - y) * zoom);
                    out.add(z + (caught.v.getFloat(q + 2) - z) * zoom);
                    out.add(caught.v.getFloat(q + 3));
                    out.add(caught.v.getFloat(q + 4));
                    for (int k = 0; k < 3; k++)
                        out.add(caught.v.getFloat(q + 5 + k) * (wind.tint() >> 16 - 8 * k & 255) / 255);
                    out.add(caught.v.getFloat(q + 8) * Math.max(0, fade));
                }
            } catch (RuntimeException e) { // a particle that only works in the world
                WindParticles.hidden(slot.entry, e);
                slot.p = null;
            }
        }
        mc.gameRenderer.lightTexture().turnOnLightLayer();
        FogRenderer.setupNoFog();
        byType.forEach((type, vertices) -> {
            try {
                RenderSystem.setShader(GameRenderer::getParticleShader);
                var buffer = type.begin(Tesselator.getInstance(), mc.getTextureManager());
                if (buffer == null) return; // draws by itself, not here
                for (int q = 0; q < vertices.size(); q += 9)
                    buffer.addVertex(matrix, vertices.getFloat(q), vertices.getFloat(q + 1), vertices.getFloat(q + 2))
                            .setUv(vertices.getFloat(q + 3), vertices.getFloat(q + 4))
                            .setColor(
                                    (int) vertices.getFloat(q + 5),
                                    (int) vertices.getFloat(q + 6),
                                    (int) vertices.getFloat(q + 7),
                                    (int) vertices.getFloat(q + 8))
                            .setLight(LightTexture.FULL_BRIGHT);
                var mesh = buffer.build();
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
