package com.repit.guidingwind.client.wind;

import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Axis;
import com.repit.guidingwind.client.Palette;
import com.repit.guidingwind.client.screen.PreviewMeshAccess;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;

/**
 * The workshop's 3D window: a small turning patch of grass with the chosen wind blowing over it, with its real images
 * (Windy's when the mod draws them, the picked particles as their own mod draws them, the object or the creature itself) and
 * the workshop's settings. Everything is carried at the same pace, like in the world. Pure drawing: nothing is spawned.
 */
public final class WindPreview3D {
    private static final Map<String, String> PARTICLE = Map.of(
            "own",
            "guidingwind:wind_streak",
            "own_fire",
            "guidingwind:wind_streak_fire",
            "windy",
            "guidingwind:windy_streak",
            "windy_fire",
            "guidingwind:windy_streak_fire",
            "firefly",
            "guidingwind:firefly",
            "bubble",
            "guidingwind:bubble",
            "footprint",
            "guidingwind:footprint",
            "dust_ball",
            "guidingwind:dust_ball",
            "mist",
            "guidingwind:mist");
    private static final Map<String, List<ResourceLocation>> FRAMES = new HashMap<>();
    /** How far the scene leans toward the viewer (radians). */
    static final float TILT = 0.45f;

    private static VertexBuffer ground;
    /** Blocks the wind has travelled in the window, up to the last drawing (seconds). */
    private static double pace, last;

    /** Resources reloaded: read the images again. */
    static void reloaded() {
        FRAMES.clear();
        if (ground != null) ground.close(); // its blocks' images have moved
        ground = null;
        WindParticles.reloaded();
    }

    /** The frames of any particle: the textures its particle file lists (empty if it has none), read once. */
    static List<ResourceLocation> framesOf(ResourceLocation particle) {
        return FRAMES.computeIfAbsent("#" + particle, s -> {
            List<ResourceLocation> out = new ArrayList<>();
            var res = Minecraft.getInstance()
                    .getResourceManager()
                    .getResource(ResourceLocation.fromNamespaceAndPath(
                            particle.getNamespace(), "particles/" + particle.getPath() + ".json"));
            if (res.isPresent())
                try (var r = res.get().openAsReader()) {
                    var j = JsonParser.parseReader(r).getAsJsonObject();
                    if (j.has("textures"))
                        for (var e : j.getAsJsonArray("textures")) out.add(ResourceLocation.parse(e.getAsString()));
                } catch (Exception ignored) {
                    // a particle file that cannot be read: no picture for it
                }
            return out;
        });
    }

    public static void draw(GuiGraphics graphics, int x0, int y0, int x1, int y1, String chosen, WindDef wind) {
        var mc = Minecraft.getInstance();
        String style = WindSkin.draw(chosen);
        Component note = null;
        String subject = style.equals("tumbleweed") || style.equals("ally") ? WindObjects.usable(wind) : null;
        if (subject != null && mc.level == null) {
            subject = null;
            note = Component.translatable("screen.guidingwind.workshop.preview.world");
        }
        // as in the world: the plain wind
        if (subject == null && (style.equals("tumbleweed") || style.equals("ally"))) style = WindSkin.draw("own");
        graphics.fill(x0, y0, x1, y1, Palette.SCENE);
        if (ground == null) { // a 7 x 7 patch of grass, two blocks deep
            List<Long> voxels = new ArrayList<>();
            long grass = Block.getId(Blocks.GRASS_BLOCK.defaultBlockState());
            long dirt = Block.getId(Blocks.DIRT.defaultBlockState());
            for (int x = 0; x < 7; x++)
                for (int z = 0; z < 7; z++) {
                    voxels.add(x | 1L << 8 | (long) z << 16 | grass << 24);
                    voxels.add(x | (long) z << 16 | dirt << 24);
                }
            ground = PreviewMeshAccess.build(voxels);
        }
        double time = System.currentTimeMillis() / 1000.0;
        float scale = Math.min(x1 - x0, y1 - y0) / (y1 - y0 < 70 ? 8f : 13f); // closer in the small windows
        graphics.enableScissor(x0, y0, x1, y1);
        graphics.flush();
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate((x0 + x1) / 2f, (y0 + y1) / 2f + scale, 200);
        pose.scale(scale, -scale, scale);
        // It lingers where the wind crosses the view, and passes quickly where one would look along it.
        float angle = (float) (time * 0.3 - 0.35 * Math.sin(time * 0.6));
        var turn = Axis.XP.rotation(TILT).mul(Axis.YP.rotation(angle));
        pose.mulPose(turn);
        // The screen's right, up and depth as seen from the turning patch: the particles face the viewer.
        var back = turn.conjugate(new Quaternionf());
        Vector3f right = back.transform(new Vector3f(1, 0, 0)),
                up = back.transform(new Vector3f(0, 1, 0)),
                eye = back.transform(new Vector3f(0, 0, 1));
        pose.translate(-3.5f, -1.5f, -3.5f);
        RenderSystem.enableDepthTest();
        if (ground != null) {
            var rt = RenderType.cutout();
            rt.setupRenderState();
            ground.bind();
            ground.drawWithShader(
                    new Matrix4f(RenderSystem.getModelViewMatrix())
                            .mul(pose.last().pose()),
                    RenderSystem.getProjectionMatrix(),
                    RenderSystem.getShader());
            VertexBuffer.unbind();
            rt.clearRenderState();
        }
        // The same wind for all: 2 blocks per second, from one side of the patch to the other, then again.
        double life = 4.0 * wind.lifetime();
        pace += Mth.clamp(time - last, 0, 0.2) * 2 * wind.speed(); // step by step: the speed can change without a jump
        last = time;
        if (subject != null) {
            boolean ally = wind.family().equals("ally"), walks = subject.startsWith("gecko:");
            int n = (int) Mth.clamp(Math.round(2 * wind.density()), 1, 4);
            Lighting.setupForEntityInInventory();
            var erd = mc.getEntityRenderDispatcher();
            erd.setRenderShadow(false);
            for (int i = 0; i < n; i++) {
                double x = Mth.positiveModulo(pace + i * 9.0 / n, 9) - 1;
                double y = 2
                        + (ally
                                ? 1.0 + Math.sin(time * 3 + i) * 0.15
                                : walks ? 0 : 0.4 + Math.abs(Math.sin(time * 5 + i)) * 0.35);
                pose.pushPose();
                pose.translate(x, y, 1.6 + i * 3.3 % 5);
                float fade = (float) Mth.clamp(Math.min(x + 1, 8 - x), 0, 1);
                WindObjects.draw(
                        subject,
                        ally,
                        wind,
                        1,
                        0,
                        (float) (pace * 60),
                        (int) (time * 20) & 0xFFFFF,
                        (float) (time * 20 % 1),
                        (float) (1.4 * wind.length() * fade),
                        Math.max(0.05f, fade),
                        LightTexture.FULL_BRIGHT,
                        pose,
                        graphics.bufferSource());
                pose.popPose();
            }
            graphics.bufferSource().endBatch();
            erd.setRenderShadow(true);
            Lighting.setupFor3DItems();
        } else if (WindPacks.custom(style)) {
            note = PreviewParticles.draw(style, pose.last().pose(), angle, eye, wind, time, pace);
        } else if (mc.getTextureManager().getTexture(TextureAtlas.LOCATION_PARTICLES) instanceof TextureAtlas atlas) {
            boolean print = style.equals("footprint"),
                    streak = PARTICLE.containsKey(style) && (style.startsWith("own") || style.startsWith("windy"));
            List<ResourceLocation> fr =
                    framesOf(ResourceLocation.parse(PARTICLE.getOrDefault(style, "guidingwind:wind_streak")));
            RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
            RenderSystem.setShaderTexture(0, TextureAtlas.LOCATION_PARTICLES);
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.depthMask(false);
            var matrix = pose.last().pose();
            var buffer =
                    Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            float glow = 0.8f + 0.2f * wind.light() / 15f; // a wind that glows is a little brighter
            int n = fr.isEmpty() ? 0 : (int) Mth.clamp(Math.round((streak ? 5 : 8) * wind.density()), 1, 40);
            // A streak's height: leaning to the viewer, but standing up as the view comes along the wind (never on its
            // side).
            Vector3f side = new Vector3f(0, 1, -eye.y * eye.z).normalize();
            // Seen along the wind a streak would be a thin line: the guide never puts one there, so it fades here.
            float along = streak ? Mth.clamp((Math.abs(eye.z) - 0.12f) / 0.2f, 0, 1) : 1;
            for (int i = 0; i < n; i++) {
                double phase = Mth.positiveModulo(time / life + i * 0.618, 1);
                float len = (float) ((style.startsWith("windy") ? 6.0 : 4.2) * wind.length()),
                        margin = streak ? len / 2 : 0.5f,
                        span = 7 + 2 * margin;
                float x = (float) Mth.positiveModulo(pace + i * span * 0.71, span) - margin,
                        z = (float) (0.8 + (i * 2.17) % 5.4);
                double a = Math.min(1, 0.95 * wind.opacity())
                        * along
                        * Mth.clamp(Math.min(phase / 0.06, (1 - phase) / 0.08), 0, 1)
                        * (print ? 1 : Mth.clamp(Math.min(x + margin, span - margin - x) / 0.8, 0, 1));
                int argb = (int) (255 * a) << 24
                        | channel(glow, wind.tint() >> 16) << 16
                        | channel(glow, wind.tint() >> 8) << 8
                        | channel(glow, wind.tint());
                int face; // the image of this moment, played as in the world
                if (streak) {
                    int per = style.startsWith("windy") ? 31 : 32, kinds = Math.max(1, fr.size() / per);
                    face = i % kinds * per + (int) (phase * per);
                } else if (style.equals("firefly")) face = (int) (time * 7 + i) % fr.size();
                else if (style.equals("bubble"))
                    face = phase < 0.93 ? 0 : 1 + (int) ((phase - 0.93) / 0.07 * (fr.size() - 1));
                else if (style.equals("dust_ball")) face = (int) ((pace + i) / 0.25) % fr.size();
                else if (style.equals("mist")) face = (int) (time * 20 / 12 + i) % fr.size();
                else face = (int) (phase * fr.size());
                TextureAtlasSprite sp = atlas.getSprite(fr.get(Mth.clamp(face, 0, fr.size() - 1)));
                float u0 = sp.getU0(), u1 = sp.getU1(), v0 = sp.getV0(), v1 = sp.getV1();
                if (print) { // prints lying on the grass, one step after the other
                    float s = (float) (0.35 * wind.length()),
                            px = 0.5f + i * 6f / n,
                            pz = 3.5f + (i % 2 == 0 ? 0.45f : -0.45f),
                            y = 2.02f;
                    quad(
                            buffer, matrix, px - s, y, pz - s, px + s, y, pz - s, px + s, y, pz + s, px - s, y, pz + s,
                            u0, v0, u1, v1, argb);
                    continue;
                }
                float y, w, h;
                Vector3f ox = right, oy = up;
                if (streak) {
                    ox = new Vector3f(1, 0, 0);
                    oy = side;
                    w = len / 2;
                    h = w * (style.startsWith("windy") ? 1 : 0.5f);
                    y = 3.0f + (i % 3) * 0.6f;
                } else if (style.equals("mist")) {
                    w = h = (float) (1.1 * wind.length());
                    y = 2.5f;
                } else if (style.equals("dust_ball")) {
                    w = h = (float) (0.35 * wind.length());
                    y = 2 + h;
                } else {
                    w = h = (float) (0.32 * wind.length());
                    y = (float) (2.9 + (i % 3) * 0.5 + 0.2 * Math.sin(time * 2 + i));
                }
                quad(
                        buffer,
                        matrix,
                        x - ox.x * w - oy.x * h,
                        y - ox.y * w - oy.y * h,
                        z - ox.z * w - oy.z * h,
                        x + ox.x * w - oy.x * h,
                        y + ox.y * w - oy.y * h,
                        z + ox.z * w - oy.z * h,
                        x + ox.x * w + oy.x * h,
                        y + ox.y * w + oy.y * h,
                        z + ox.z * w + oy.z * h,
                        x - ox.x * w + oy.x * h,
                        y - ox.y * w + oy.y * h,
                        z - ox.z * w + oy.z * h,
                        u0,
                        v1,
                        u1,
                        v0,
                        argb);
            }
            var mesh = buffer.build();
            if (mesh != null) BufferUploader.drawWithShader(mesh);
            RenderSystem.depthMask(true);
            RenderSystem.disableBlend();
        }
        pose.popPose();
        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
        if (note != null)
            graphics.drawWordWrap(
                    mc.font,
                    note,
                    x0 + 4,
                    y1 - 4 - mc.font.wordWrapHeight(note, x1 - x0 - 8),
                    x1 - x0 - 8,
                    Palette.TEXT);
        graphics.disableScissor();
    }

    /** One colour channel of the tint, at this brightness. */
    private static int channel(float own, int tint) {
        return (int) (Mth.clamp(own, 0, 1) * (tint & 255));
    }

    private static void quad(
            BufferBuilder buffer,
            Matrix4f matrix,
            float ax,
            float ay,
            float az,
            float bx,
            float by,
            float bz,
            float cx,
            float cy,
            float cz,
            float dx,
            float dy,
            float dz,
            float u0,
            float v0,
            float u1,
            float v1,
            int argb) {
        buffer.addVertex(matrix, ax, ay, az).setUv(u0, v0).setColor(argb);
        buffer.addVertex(matrix, bx, by, bz).setUv(u1, v0).setColor(argb);
        buffer.addVertex(matrix, cx, cy, cz).setUv(u1, v1).setColor(argb);
        buffer.addVertex(matrix, dx, dy, dz).setUv(u0, v1).setColor(argb);
        // back face too: the band is seen from both sides as the scene turns
        buffer.addVertex(matrix, dx, dy, dz).setUv(u0, v1).setColor(argb);
        buffer.addVertex(matrix, cx, cy, cz).setUv(u1, v1).setColor(argb);
        buffer.addVertex(matrix, bx, by, bz).setUv(u1, v0).setColor(argb);
        buffer.addVertex(matrix, ax, ay, az).setUv(u0, v0).setColor(argb);
    }

    private WindPreview3D() {}
}
