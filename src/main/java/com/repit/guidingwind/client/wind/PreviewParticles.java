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
import net.minecraft.world.entity.player.Player;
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

        /** As many particles as the settings ask for, of the entries chosen now. */
        void follow(WindDef wind, Player player) {
            if (!mix.equals(wind.particles())) {
                if (mix.size() != wind.particles().size()) drop();
                else
                    for (int i = 0; i < slots.size(); i++)
                        change(i, wind.particles().get(i % mix.size()));
                mix = wind.particles();
            }
            if (slots.isEmpty()) origin = player.getEyePosition();
            int n = (int) Mth.clamp(Math.round(8 * wind.density()), mix.size(), Math.max(40, mix.size()));
            while (slots.size() > n) remove(slots.removeLast());
            while (slots.size() < n) slots.add(new Slot(mix.get(slots.size() % mix.size())));
        }

        /** Other settings: rebuilt on the spot, where it was. */
        private void change(int i, String entry) {
            Slot old = slots.get(i);
            if (old.entry.equals(entry)) return;
            remove(old);
            Slot s = new Slot(entry);
            s.resume = Math.max(6, old.age);
            slots.set(i, s);
        }

        void drop() {
            slots.forEach(Box::remove);
            slots.clear();
        }

        private static void remove(Slot slot) {
            if (slot.p != null) slot.p.remove();
        }
    }

    private static final Map<String, Box> BOXES = new HashMap<>();
    private static final View VIEW = new View();

    /** The window closed. */
    static void clear() {
        BOXES.values().forEach(Box::drop);
        BOXES.clear();
    }

    /** Draws the mix of this wind; returns what to tell the player, or null. {@code pace}: blocks travelled so far. */
    static Component draw(
            String style, Matrix4f matrix, WindPreview3D.Look look, WindDef wind, double time, double pace) {
        var mc = Minecraft.getInstance();
        if (wind.particles().isEmpty()) return Component.translatable("screen.guidingwind.workshop.preview.empty");
        if (mc.level == null || mc.player == null)
            return Component.translatable("screen.guidingwind.workshop.preview.world");
        Box box = BOXES.computeIfAbsent(style, k -> new Box());
        box.follow(wind, mc.player);
        long now = (long) (time * 20);
        int ticks = (int) Mth.clamp(now - box.lastTick, 0, 4);
        box.lastTick = now;
        VIEW.aim(box.origin, look.angle());
        Map<ParticleRenderType, FloatArrayList> byType = new LinkedHashMap<>();
        float pt = (float) (time * 20 - now);
        for (int i = 0; i < box.slots.size(); i++) {
            Slot slot = box.slots.get(i);
            float span = 8;
            var at = new Vector3f( // on the patch
                    (float) Mth.positiveModulo(pace + i * span * 0.71, span) - 0.5f, 2.9f + (i % 3) * 0.5f, (float)
                            (0.8 + (i * 2.17) % 5.4));
            Vec3 place = box.origin.add(at.x, at.y, at.z); // in the world
            try {
                if ((slot.p == null || slot.age >= slot.life) && !renew(slot, i, place, look.eye(), wind)) continue;
                for (int k = 0; k < ticks; k++) {
                    slot.age++;
                    slot.playing = slot.playing && WindParticles.play(slot.p, speed(wind), 0, 0);
                }
                show(slot, at, place, pt, wind, byType);
            } catch (RuntimeException e) { // a particle that only works in the world
                WindParticles.hidden(slot.entry, e);
                slot.p = null;
            }
        }
        paint(byType, matrix, box);
        for (String e : box.mix) {
            Component why = WindParticles.problem(e);
            if (why != null) return why;
        }
        return null;
    }

    /** How fast the particles are told they go, in blocks per tick. */
    private static double speed(WindDef wind) {
        return 0.1 * Math.max(0.1, wind.speed());
    }

    /** A new particle in the place of one that is over. False: it cannot be built, tried again in a second. */
    private static boolean renew(Slot slot, int i, Vec3 place, Vector3f eye, WindDef wind) {
        if (slot.p != null) {
            slot.p.remove();
            if (!slot.drew) WindParticles.hidden(slot.entry, null);
        }
        WindStreakParticle.viewer = new Vec3(place.x + eye.x * 20, place.y + eye.y * 20, place.z + eye.z * 20);
        try {
            slot.p = WindParticles.make(slot.entry, place.x, place.y, place.z, speed(wind), 0, 0);
        } finally {
            WindStreakParticle.viewer = null;
        }
        double part = slot.age == 0 ? 0.4 + 0.6 * (i * 0.618 % 1) : 1; // not all at once
        slot.life = (int) Math.max(10, 80 * wind.lifetime() * part);
        slot.age = 0;
        slot.playing = true;
        if (slot.p == null) {
            slot.life = 20;
            slot.age = 1;
            return false;
        }
        slot.p.setLifetime(slot.life + 2);
        if (slot.resume > 0) {
            slot.age = Math.min(slot.resume, slot.life - 1);
            slot.resume = 0;
        }
        ((ParticleAccess) slot.p).guidingwind$physics(false);
        return true;
    }

    /** Lets the particle draw itself in the world, and puts what it drew on the patch, with the others of its kind. */
    private static void show(
            Slot slot,
            Vector3f at,
            Vec3 place,
            float pt,
            WindDef wind,
            Map<ParticleRenderType, FloatArrayList> byType) {
        var access = (ParticleAccess) slot.p;
        access.guidingwind$xo(place.x);
        access.guidingwind$yo(place.y);
        access.guidingwind$zo(place.z);
        slot.p.setPos(place.x, place.y, place.z);
        var caught = new Catch();
        slot.p.render(caught, VIEW, pt);
        FloatArrayList v = caught.v;
        int size = v.size() / 36 * 36; // whole quads only
        float far = 0;
        for (int q = 0; q < size; q += 9) {
            far = Math.max(far, Math.abs(v.getFloat(q) - at.x));
            far = Math.max(far, Math.abs(v.getFloat(q + 1) - at.y));
            far = Math.max(far, Math.abs(v.getFloat(q + 2) - at.z));
        }
        if (far > 0) slot.drew = true;
        slot.extent = Math.max(slot.extent, far);
        if (slot.extent <= 0) return;
        // Small ones are enlarged to be seen, huge ones kept inside the window; then the size setting.
        float zoom = (float)
                ((slot.extent < 0.35f ? Math.min(4, 0.35f / slot.extent) : slot.extent > 2.5f ? 2.5f / slot.extent : 1)
                        * wind.length());
        float fade = (float) (Math.min(1, wind.opacity())
                * Mth.clamp(Math.min(at.x + 0.5, 7.5 - at.x) / 0.8, 0, 1)
                * Math.min(1, Math.min((slot.age + pt) / 6, (slot.life - slot.age) / 10f)));
        var out = byType.computeIfAbsent(WindRider.type(slot.p), k -> new FloatArrayList());
        for (int q = 0; q < size; q += 9) {
            out.add(at.x + (v.getFloat(q) - at.x) * zoom);
            out.add(at.y + (v.getFloat(q + 1) - at.y) * zoom);
            out.add(at.z + (v.getFloat(q + 2) - at.z) * zoom);
            out.add(v.getFloat(q + 3));
            out.add(v.getFloat(q + 4));
            for (int k = 0; k < 3; k++) out.add(v.getFloat(q + 5 + k) * (wind.tint() >> 16 - 8 * k & 255) / 255);
            out.add(v.getFloat(q + 8) * Math.max(0, fade));
        }
    }

    /** Everything caught, each kind with the way of drawing its own mod gave it. */
    private static void paint(Map<ParticleRenderType, FloatArrayList> byType, Matrix4f matrix, Box box) {
        var mc = Minecraft.getInstance();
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
            } catch (RuntimeException e) { // another mod's way of drawing that only works in the world
                for (Slot s : box.slots)
                    if (s.p != null && WindRider.type(s.p) == type) WindParticles.hidden(s.entry, e);
            }
        });
        mc.gameRenderer.lightTexture().turnOffLightLayer();
        RenderSystem.depthMask(true);
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
    }

    private PreviewParticles() {}
}
