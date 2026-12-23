package com.repit.guidingwind.client;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Axis;
import com.repit.guidingwind.client.screen.PreviewMeshAccess;
import com.repit.guidingwind.client.wind.GhostBuffers;
import com.repit.guidingwind.guide.GuidePath;
import com.repit.guidingwind.guide.GuideScene;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

/** The guide's window: it walks through a small scene, on the path the game would find there, drawn as a red dotted line. */
final class GuidePreview {
    /** How fast it walks, in blocks per second. */
    private static final double PACE = 2.6;

    private static @Nullable VertexBuffer ground;
    private static GuideScene scene = GuideScene.of("hills");
    private static String sceneName = "", shape = "", held = "";
    private static GuidePath.Can can = GuidePath.Can.SWIM;
    private static List<Vec3> way = List.of();
    private static boolean reached;
    private static @Nullable LivingEntity mob;
    private static double along, total, last;
    private static int ticks;

    static void clear() {
        if (ground != null) ground.close();
        ground = null;
        sceneName = shape = "";
        mob = null;
    }

    /** Where it is this moment: its place on the path, how high above it, what it does, and between which two ticks. */
    private record Step(Vec3 at, double lift, String motion, float pt) {}

    /** What to tell the player about this guide in this scene, or null. */
    static @Nullable Component draw(GuiGraphics graphics, int x0, int y0, int x1, int y1, String name, GuideDef def) {
        var mc = Minecraft.getInstance();
        graphics.fill(x0, y0, x1, y1, Palette.SCENE);
        if (mc.level == null) return Component.translatable("screen.guidingwind.workshop.preview.world");
        String subject = def.usable();
        if (subject == null) return Component.translatable("screen.guidingwind.guide.none");
        showScene(name);
        showCreature(subject, mc.level);
        if (mob == null) return Component.translatable("screen.guidingwind.guide.none");
        if (!def.holds().equals(held)) {
            held = def.holds();
            mob.setItemSlot(EquipmentSlot.MAINHAND, def.held());
        }
        findWay(MobGuide.can(def, mob, subject));
        double time = System.currentTimeMillis() % 100_000_000 / 1000.0;
        Step step = walk(mob, MobGuide.glides(def, mob, subject), time);

        float scale = Math.min((x1 - x0) / 23f, (y1 - y0) / 15f);
        graphics.enableScissor(x0, y0, x1, y1);
        graphics.flush();
        PoseStack pose = graphics.pose();
        pose.pushPose();
        pose.translate((x0 + x1) / 2f, (y0 + y1) / 2f + scale * 1.5f, 300);
        pose.scale(scale, -scale, scale);
        pose.mulPose(Axis.XP.rotation(0.6f));
        // sways, always seen from the open side
        pose.mulPose(Axis.YP.rotation((float) (0.35 + Math.sin(time * 0.25) * 0.25)));
        pose.translate(-GuideScene.X / 2f, -2, -GuideScene.Z / 2f);
        RenderSystem.enableDepthTest();
        PreviewMeshAccess.draw(ground, pose);
        drawWay(pose.last().pose());
        if (!drawCreature(graphics, mob, def, subject, step)) mob = null;
        pose.popPose();
        RenderSystem.disableBlend();
        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
        graphics.disableScissor();
        return reached
                ? null
                : Component.translatable("screen.guidingwind.guide.blocked."
                        + (name.equals("shore") ? "water" : name.equals("lava") ? "lava" : "other"));
    }

    private static void showScene(String name) {
        if (name.equals(sceneName)) return;
        if (ground != null) ground.close();
        scene = GuideScene.of(name);
        ground = PreviewMeshAccess.build(scene.voxels());
        sceneName = name;
        way = List.of();
    }

    /** A model has no body of its own: a pig walks for it, unseen. */
    private static void showCreature(String subject, Level level) {
        if (subject.equals(shape)) return;
        boolean model = subject.startsWith("gecko:") || subject.startsWith("model:");
        mob = SafeDraw.living(model ? EntityType.PIG : GuideDef.creature(subject), level);
        shape = subject;
        held = "";
        way = List.of();
    }

    /** The path the game finds here for what it can do now; the same as before when nothing changed. */
    private static void findWay(GuidePath.Can now) {
        if (!way.isEmpty() && now.equals(can)) return;
        can = now;
        var path = scene.path(can);
        way = WayShape.smooth(path.steps(), path);
        reached = path.reached();
        along = total = 0;
        for (int i = 1; i < way.size(); i++) total += way.get(i).distanceTo(way.get(i - 1));
    }

    /** One step further along the way, the body turned and its legs moved accordingly. */
    private static Step walk(LivingEntity body, boolean glides, double time) {
        double dt = Mth.clamp(time - last, 0, 0.1);
        last = time;
        along += dt * PACE;
        if (along > total + 2) along = 0; // looks around a moment at the end, then starts again
        boolean go = along < total;
        Vec3 at = point(along), ahead = point(Math.min(total, along + 0.6));
        boolean wet =
                scene.getFluidState(BlockPos.containing(at.x, at.y - 0.1, at.z)).is(FluidTags.WATER);
        boolean swims = wet && !can.onWater();
        double hop = !glides && !swims && Math.abs(ahead.y - at.y) > 0.05 ? 0.35 : 0,
                lift = glides ? 0.5 + Math.sin(time * 2) * 0.1 : hop;
        if (go && ahead.distanceToSqr(at) > 1.0E-4) {
            float toward = (float) Math.toDegrees(Math.atan2(-(ahead.x - at.x), ahead.z - at.z));
            body.yBodyRot = Mth.approachDegrees(body.yBodyRot, toward, (float) (dt * 300));
        }
        body.yBodyRotO = body.yHeadRot = body.yHeadRotO = body.yBodyRot;
        body.setYRot(body.yBodyRot);
        body.yRotO = body.yBodyRot;
        for (int now20 = (int) (time * 20); ticks != now20; ticks = now20)
            body.walkAnimation.update(go && !glides ? (float) (PACE / 20 * 4) : 0, 0.4f);
        body.tickCount = (int) (time * 20) & 0xFFFFF;
        String motion = !go ? "idle" : glides ? "glide" : swims ? "swim" : wet ? "water_walk" : "walk";
        return new Step(at, lift, motion, (float) (time * 20 % 1));
    }

    /** The path in red dashes, and the fluids' surface. */
    private static void drawWay(Matrix4f matrix) {
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        var buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (double d = 0.1; d < total; d += 0.75) dash(buffer, matrix, point(d), point(Math.min(total, d + 0.45)));
        for (int x = 0; x < GuideScene.X; x++)
            for (int z = 0; z < GuideScene.Z; z++) {
                var f = scene.getFluidState(new BlockPos(x, 1, z));
                if (f.isEmpty()) continue;
                int c = f.is(FluidTags.LAVA) ? 0xFFE8701A : 0x903A68D8;
                flat(buffer, matrix, x, 1.88f, z, x + 1, z + 1, c);
            }
        var mesh = buffer.build();
        if (mesh != null) BufferUploader.drawWithShader(mesh);
        RenderSystem.enableCull();
    }

    /** False: its mod could not draw it. */
    private static boolean drawCreature(
            GuiGraphics graphics, LivingEntity body, GuideDef def, String subject, Step step) {
        Lighting.setupForEntityInInventory();
        var erd = Minecraft.getInstance().getEntityRenderDispatcher();
        erd.setRenderShadow(false);
        PoseStack pose = graphics.pose();
        pose.translate(step.at.x, step.at.y + step.lift, step.at.z);
        float size = (float) MobGuide.shrink(body, def, subject);
        pose.scale(size, size, size);
        var buffers = graphics.bufferSource();
        MultiBufferSource look = def.ghost() ? new GhostBuffers(buffers, 0.45f) : buffers;
        int light = LightTexture.FULL_BRIGHT;
        boolean drawn = SafeDraw.draw(pose, body.getType(), () -> {
            if (subject.startsWith("gecko:") || subject.startsWith("model:"))
                MobGuide.drawModel(subject, def, step.motion, PACE / 20, body, step.pt, light, pose, look, buffers);
            else erd.render(body, 0, 0, 0, body.yBodyRot, step.pt, pose, look, light);
            buffers.endBatch();
        });
        erd.setRenderShadow(true);
        Lighting.setupFor3DItems();
        return drawn;
    }

    private static Vec3 point(double at) {
        for (int i = 1; i < way.size(); i++) {
            double l = way.get(i).distanceTo(way.get(i - 1));
            if (at <= l) return way.get(i - 1).lerp(way.get(i), l < 1.0E-6 ? 0 : at / l);
            at -= l;
        }
        return way.isEmpty() ? Vec3.ZERO : way.getLast();
    }

    /** One dash: a small red bar just above the ground, thick enough to be seen from the side. */
    private static void dash(BufferBuilder buffer, Matrix4f matrix, Vec3 from, Vec3 color) {
        double dx = color.x - from.x, dz = color.z - from.z, length = Math.max(1.0E-4, Math.sqrt(dx * dx + dz * dz));
        float nx = (float) (-dz / length * 0.11),
                nz = (float) (dx / length * 0.11),
                ya = (float) from.y + 0.05f,
                yc = (float) color.y + 0.05f,
                h = 0.12f;
        int top = 0xFFE02020, side = 0xFFA01010;
        buffer.addVertex(matrix, (float) from.x + nx, ya + h, (float) from.z + nz)
                .setColor(top);
        buffer.addVertex(matrix, (float) color.x + nx, yc + h, (float) color.z + nz)
                .setColor(top);
        buffer.addVertex(matrix, (float) color.x - nx, yc + h, (float) color.z - nz)
                .setColor(top);
        buffer.addVertex(matrix, (float) from.x - nx, ya + h, (float) from.z - nz)
                .setColor(top);
        for (int s = -1; s <= 1; s += 2) {
            buffer.addVertex(matrix, (float) from.x + nx * s, ya, (float) from.z + nz * s)
                    .setColor(side);
            buffer.addVertex(matrix, (float) color.x + nx * s, yc, (float) color.z + nz * s)
                    .setColor(side);
            buffer.addVertex(matrix, (float) color.x + nx * s, yc + h, (float) color.z + nz * s)
                    .setColor(side);
            buffer.addVertex(matrix, (float) from.x + nx * s, ya + h, (float) from.z + nz * s)
                    .setColor(side);
        }
    }

    private static void flat(
            BufferBuilder buffer, Matrix4f matrix, float x0, float y, float z0, float x1, float z1, int c) {
        buffer.addVertex(matrix, x0, y, z0).setColor(c);
        buffer.addVertex(matrix, x0, y, z1).setColor(c);
        buffer.addVertex(matrix, x1, y, z1).setColor(c);
        buffer.addVertex(matrix, x1, y, z0).setColor(c);
    }

    private GuidePreview() {}
}
