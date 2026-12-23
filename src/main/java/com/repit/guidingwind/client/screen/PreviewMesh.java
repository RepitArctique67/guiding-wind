package com.repit.guidingwind.client.screen;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.repit.guidingwind.client.SafeDraw;
import com.repit.guidingwind.value.BiomePreview;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.RenderShape;
import org.joml.Matrix4f;

/**
 * The book's 3D previews (structures, biome islands, caves, sea slices), built once into a GPU mesh when they arrive,
 * then drawn each frame in one call: thousands of blocks cost about the same as a handful. The creatures of a sea
 * slice are made once too.
 */
final class PreviewMesh {
    private static VertexBuffer mesh;
    private static List<Long> meshOf;
    private static final List<Swimmer> creatures = new ArrayList<>();
    private static boolean scanned; // the preview's creatures were looked for

    /** A creature of a sea slice: where it starts, how fast it goes (negative: to the left), and its own moment of the bobbing. */
    private record Swimmer(Entity entity, double x, double y, double z, double speed, double phase) {}

    static void draw(List<Long> voxels, PoseStack pose) {
        if (meshOf != voxels) {
            if (mesh != null) mesh.close();
            mesh = build(voxels);
            meshOf = voxels;
            creatures.clear();
            scanned = false;
        }
        draw(mesh, pose);
    }

    /** One of these meshes where the pose stands; nothing when there is none. */
    static void draw(VertexBuffer mesh, PoseStack pose) {
        if (mesh == null) return;
        RenderType rt = RenderType.cutout();
        rt.setupRenderState();
        var mv = new Matrix4f(RenderSystem.getModelViewMatrix()).mul(pose.last().pose());
        mesh.bind();
        mesh.drawWithShader(mv, RenderSystem.getProjectionMatrix(), RenderSystem.getShader());
        VertexBuffer.unbind();
        rt.clearRenderState();
    }

    /** All block models of the preview into one mesh, with the usual face shading (top light, sides darker, bottom darkest). */
    static VertexBuffer build(List<Long> v) {
        ByteBufferBuilder bytes = new ByteBufferBuilder(1 << 18);
        BufferBuilder builder = new BufferBuilder(bytes, VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
        VertexConsumer shaded = new Shaded(builder);
        MultiBufferSource source = type -> shaded;
        var dispatcher = Minecraft.getInstance().getBlockRenderer();
        PoseStack ps = new PoseStack();
        for (long packed : v) {
            if (packed < 0) continue;
            var state = Block.stateById((int) (packed >>> 24));
            if (state.isAir() || state.getBlock() instanceof LiquidBlock || state.getRenderShape() != RenderShape.MODEL)
                continue;
            PoseStack.Pose before = ps.last();
            ps.pushPose();
            ps.translate(packed & 255, packed >> 8 & 255, packed >> 16 & 255);
            try {
                dispatcher.renderSingleBlock(state, ps, source, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
            } catch (RuntimeException | LinkageError ignored) {
                // a block that another mod cannot draw here: left out of the preview
            }
            SafeDraw.unwind(ps, before);
        }
        var data = builder.build();
        if (data == null) {
            bytes.close();
            return null;
        }
        VertexBuffer vb = new VertexBuffer(VertexBuffer.Usage.STATIC);
        vb.bind();
        vb.upload(data);
        VertexBuffer.unbind();
        bytes.close();
        return vb;
    }

    /**
     * The creatures of a sea slice, swimming: each glides left or right at its own pace and loops around the slice,
     * bobbing a little, its tail and fins animated (their age follows the clock). Made once, moved each frame.
     */
    static void drawCreatures(List<Long> v, PoseStack pose, MultiBufferSource buffers, int minX, int maxX) {
        var mc = Minecraft.getInstance();
        if (mc.level == null) return;
        if (!scanned) {
            scanned = true;
            for (long packed : v)
                if (packed <= -BiomePreview.ENTITY) addCreature(-packed - BiomePreview.ENTITY, mc.level);
        }
        double time = (System.currentTimeMillis() % 3_600_000L) / 1000.0, span = Math.max(8, maxX - minX + 6);
        var erd = mc.getEntityRenderDispatcher();
        erd.setRenderShadow(false);
        for (Swimmer swimmer : creatures) {
            Entity shown = swimmer.entity;
            if (SafeDraw.failed(shown.getType())) continue;
            double x = minX
                    - 3
                    + Math.floorMod((long) ((swimmer.x - minX + 3 + swimmer.speed * time) * 1000), (long) (span * 1000))
                            / 1000.0;
            double y = swimmer.y + 0.25 + 0.3 * Math.sin(time * 1.3 + swimmer.phase);
            face(shown, swimmer.speed > 0 ? -90 : 90);
            shown.tickCount = (int) (time * 20);
            // Drawn larger than life (about two blocks long), so a fish reads at the book's scale.
            float big = (float) Math.max(1, Math.min(4, 2.2 / Math.max(0.2, shown.getBbWidth())));
            pose.pushPose();
            pose.translate(x + 0.5, y, swimmer.z + 0.5);
            pose.scale(big, big, big);
            SafeDraw.draw(
                    pose,
                    shown.getType(),
                    () -> erd.render(
                            shown, 0, 0, 0, 0, (float) (time * 20 % 1), pose, buffers, LightTexture.FULL_BRIGHT));
            pose.popPose();
        }
        erd.setRenderShadow(true);
    }

    /** Makes the creature of this cell (its type and its place, as in the server's answer), unless its mod cannot. */
    private static void addCreature(long cell, Level level) {
        var type = BuiltInRegistries.ENTITY_TYPE.byId((int) (cell >>> 24));
        if (SafeDraw.failed(type)) return;
        Entity entity;
        try {
            entity = type.create(level);
        } catch (RuntimeException | LinkageError x) {
            SafeDraw.fail(type, x);
            return;
        }
        if (entity == null) return;
        inWater(entity);
        int n = creatures.size();
        double way = ((cell * 31 + n) & 1) == 0 ? 1 : -1, speed = 0.5 + ((cell >> 3) + n * 7 & 7) * 0.12;
        creatures.add(new Swimmer(entity, cell & 255, cell >> 8 & 255, cell >> 16 & 255, way * speed, n * 1.7));
    }

    /** Turned this way at once, body and head. */
    private static void face(Entity entity, float yaw) {
        entity.setYRot(yaw);
        entity.yRotO = yaw;
        if (entity instanceof LivingEntity le) le.yBodyRot = le.yBodyRotO = le.yHeadRot = le.yHeadRotO = yaw;
    }

    /** A creature made out of the world is "out of water" (fish flop on their side): tell it it swims. */
    private static void inWater(Entity entity) {
        try {
            var f = Entity.class.getDeclaredField("wasTouchingWater");
            f.setAccessible(true);
            f.setBoolean(entity, true);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // only for looks: without it, the creature is drawn as if on land
        }
    }

    /** Passes vertices on, darkening each face by its direction, as the world's flat shading does. */
    private record Shaded(VertexConsumer to) implements VertexConsumer {
        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            return to.addVertex(x, y, z);
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            return to.setColor(r, g, b, a);
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            return to.setUv(u, v);
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            return to.setUv1(u, v);
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            return to.setUv2(u, v);
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            return to.setNormal(x, y, z);
        }

        @Override
        public void addVertex(
                float x,
                float y,
                float z,
                int color,
                float u,
                float v,
                int overlay,
                int light,
                float nx,
                float ny,
                float nz) {
            float s = ny > 0.5f ? 1f : ny < -0.5f ? 0.5f : Math.abs(nz) > 0.5f ? 0.8f : 0.6f;
            int r = (int) ((color >> 16 & 255) * s), g = (int) ((color >> 8 & 255) * s), b = (int) ((color & 255) * s);
            to.addVertex(x, y, z, color & 0xFF000000 | r << 16 | g << 8 | b, u, v, overlay, light, nx, ny, nz);
        }
    }

    /** The book closed: give the preview's GPU memory back. */
    static void release() {
        if (mesh != null) mesh.close();
        mesh = null;
        meshOf = null;
        creatures.clear();
        scanned = false;
    }

    private PreviewMesh() {}
}
