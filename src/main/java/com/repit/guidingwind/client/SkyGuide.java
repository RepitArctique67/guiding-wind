package com.repit.guidingwind.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Where the stars point. The guiding direction is a point of the sky at the goal's bearing, 25
 * degrees above the horizon. Drawn with the sky (stage AFTER_SKY: behind terrain, never cut by the
 * render distance, no trail): the Raido rune drawn with a few stars, Spyglass Astronomy or not.
 */
public final class SkyGuide {
    private static final double ELEVATION = Math.toRadians(25);
    private static final double DIST = 120;
    /** The Raido rune (R), the compass's sign, drawn with 11 stars: (right, up) in degrees around its centre. */
    private static final float[][] STARS = {
        {0, 6},
        {0, 3},
        {0, 0},
        {0, -3},
        {0, -6},
        {1.5f, 4.5f},
        {3, 3},
        {1.5f, 1.6f},
        {1.3f, -1.4f},
        {2.4f, -3.7f},
        {3.5f, -6}
    };
    /** Faint lines between the stars, like a constellation drawing. */
    private static final int[][] LINES = {
        {0, 1}, {1, 2}, {2, 3}, {3, 4}, {0, 5}, {5, 6}, {6, 7}, {7, 2}, {2, 8}, {8, 9}, {9, 10}
    };

    private static boolean active;
    private static Vec3 dir = new Vec3(1, 0, 0);
    private static Vec3 shown;
    private static float fade;
    private static long lastNanos;
    private static final float FADE_S = 0.8f;

    static void point(double dx, double dz) {
        dir = new Vec3(dx * Math.cos(ELEVATION), Math.sin(ELEVATION), dz * Math.cos(ELEVATION));
        active = true;
    }

    static void clear() {
        active = false;
    }

    /** Another world: gone at once, without fading. */
    static void reset() {
        active = false;
        shown = null;
        fade = 0;
    }

    static Vec3 direction() {
        return dir;
    }

    /** The rune, drawn as part of the sky (stage AFTER_SKY), Spyglass Astronomy or not. */
    public static void render(RenderLevelStageEvent event) {
        // Same stage and matrices as the soul lantern ghosts (known to work with Sodium/Iris): after the
        // translucent blocks, camera-relative positions. At 200 blocks with depth testing, terrain hides it
        // where it should, and open sky shows it: it reads as part of the sky.
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        // Fade: a new destination fades the rune out, then in at its new place; stopping fades it out.
        long now = System.nanoTime();
        float dt = lastNanos == 0 ? 0 : Math.min(0.1f, (now - lastNanos) / 1e9f);
        lastNanos = now;
        // Walking turns the bearing slowly: follow it. Only a jump (a new destination) fades out and in.
        boolean same = active && shown != null && shown.dot(SkyGuide.dir) > 0.98;
        if (same) shown = SkyGuide.dir;
        if (same) fade = Math.min(1, fade + dt / FADE_S);
        else {
            fade = Math.max(0, fade - dt / FADE_S);
            if (fade == 0 && active) shown = SkyGuide.dir;
        }
        if (fade <= 0 || shown == null) return;
        Vec3 dir = shown; // the direction being drawn (it lags behind a change, while fading)
        var cam = event.getCamera();
        Vector3f left = cam.getLeftVector(), up = cam.getUpVector();
        Vec3 right = new Vec3(-dir.z, 0, dir.x).normalize(),
                skyUp = dir.cross(right).normalize().scale(-1);
        var pose = event.getPoseStack().last().pose();
        var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        var buf = buffers.getBuffer(RenderType.lightning()); // additive glow, position + colour
        // Crisp and readable: the rune is drawn larger (1.8 deg per unit), with thin solid lines and small
        // sharp square stars like vanilla's, no soft halo (it blurred the shape).
        double unit = Math.toRadians(0.225) * DIST; // 75 % smaller than the first version
        float twinkle = (0.85f + 0.15f * (float) Math.sin(System.currentTimeMillis() / 400.0)) * fade;
        for (int[] line : LINES) {
            Vec3 from = dir.scale(DIST)
                    .add(right.scale(STARS[line[0]][0] * unit))
                    .add(skyUp.scale(STARS[line[0]][1] * unit));
            Vec3 to = dir.scale(DIST)
                    .add(right.scale(STARS[line[1]][0] * unit))
                    .add(skyUp.scale(STARS[line[1]][1] * unit));
            Vec3 side = to.subtract(from).cross(dir).normalize().scale(0.045);
            int la = (int) (110 * twinkle);
            buf.addVertex(pose, (float) (from.x - side.x), (float) (from.y - side.y), (float) (from.z - side.z))
                    .setColor(200, 215, 255, la);
            buf.addVertex(pose, (float) (to.x - side.x), (float) (to.y - side.y), (float) (to.z - side.z))
                    .setColor(200, 215, 255, la);
            buf.addVertex(pose, (float) (to.x + side.x), (float) (to.y + side.y), (float) (to.z + side.z))
                    .setColor(200, 215, 255, la);
            buf.addVertex(pose, (float) (from.x + side.x), (float) (from.y + side.y), (float) (from.z + side.z))
                    .setColor(200, 215, 255, la);
            // the same quad the other way round: the render type culls back faces, and a line can face either way
            buf.addVertex(pose, (float) (from.x + side.x), (float) (from.y + side.y), (float) (from.z + side.z))
                    .setColor(200, 215, 255, la);
            buf.addVertex(pose, (float) (to.x + side.x), (float) (to.y + side.y), (float) (to.z + side.z))
                    .setColor(200, 215, 255, la);
            buf.addVertex(pose, (float) (to.x - side.x), (float) (to.y - side.y), (float) (to.z - side.z))
                    .setColor(200, 215, 255, la);
            buf.addVertex(pose, (float) (from.x - side.x), (float) (from.y - side.y), (float) (from.z - side.z))
                    .setColor(200, 215, 255, la);
        }
        for (float[] s : STARS) {
            Vec3 c = dir.scale(DIST).add(right.scale(s[0] * unit)).add(skyUp.scale(s[1] * unit));
            star(buf, pose, left, up, c, 0.2f, (int) (255 * twinkle)); // a sharp bright point
        }
        // No fog on the rune: terrain fog is cylindrical, so its lower stars (farther horizontally) faded out.
        float fogStart = RenderSystem.getShaderFogStart();
        RenderSystem.setShaderFogStart(Float.MAX_VALUE);
        buffers.endBatch(RenderType.lightning());
        RenderSystem.setShaderFogStart(fogStart);
    }

    private static void star(
            VertexConsumer buf, Matrix4f pose, Vector3f left, Vector3f up, Vec3 center, float size, int alpha) {
        float lx = left.x() * size,
                ly = left.y() * size,
                lz = left.z() * size,
                ux = up.x() * size,
                uy = up.y() * size,
                uz = up.z() * size;
        buf.addVertex(pose, (float) center.x + lx - ux, (float) center.y + ly - uy, (float) center.z + lz - uz)
                .setColor(255, 245, 210, alpha);
        buf.addVertex(pose, (float) center.x - lx - ux, (float) center.y - ly - uy, (float) center.z - lz - uz)
                .setColor(255, 245, 210, alpha);
        buf.addVertex(pose, (float) center.x - lx + ux, (float) center.y - ly + uy, (float) center.z - lz + uz)
                .setColor(255, 245, 210, alpha);
        buf.addVertex(pose, (float) center.x + lx + ux, (float) center.y + ly + uy, (float) center.z + lz + uz)
                .setColor(255, 245, 210, alpha);
        buf.addVertex(pose, (float) center.x + lx + ux, (float) center.y + ly + uy, (float) center.z + lz + uz)
                .setColor(255, 245, 210, alpha); // back face too
        buf.addVertex(pose, (float) center.x - lx + ux, (float) center.y - ly + uy, (float) center.z - lz + uz)
                .setColor(255, 245, 210, alpha);
        buf.addVertex(pose, (float) center.x - lx - ux, (float) center.y - ly - uy, (float) center.z - lz - uz)
                .setColor(255, 245, 210, alpha);
        buf.addVertex(pose, (float) center.x + lx - ux, (float) center.y + ly - uy, (float) center.z + lz - uz)
                .setColor(255, 245, 210, alpha);
    }

    private SkyGuide() {}
}
