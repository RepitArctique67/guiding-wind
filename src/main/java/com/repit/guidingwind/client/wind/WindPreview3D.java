package com.repit.guidingwind.client.wind;

import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.math.Axis;
import com.repit.guidingwind.client.Palette;
import com.repit.guidingwind.client.screen.PreviewMeshAccess;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;

/**
 * The workshop's 3D window: a small turning patch of grass with the chosen wind blowing over it, with its real images
 * (Windy's when the mod draws them, the picked particles as their own mod draws them, the object or the creature itself) and
 * the workshop's settings. Everything is carried at the same pace, like in the world. Pure drawing: nothing is spawned.
 */
public final class WindPreview3D {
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

    /** The turning patch as one looks at it: its angle, and the screen's right, up and depth as seen from the patch. */
    record Look(float angle, Quaternionf turn, Vector3f right, Vector3f up, Vector3f eye) {
        static Look at(double time) {
            // It lingers where the wind crosses the view, and passes quickly where one would look along it.
            float angle = (float) (time * 0.3 - 0.35 * Math.sin(time * 0.6));
            var turn = Axis.XP.rotation(TILT).mul(Axis.YP.rotation(angle));
            var back = turn.conjugate(new Quaternionf());
            return new Look(
                    angle,
                    turn,
                    back.transform(new Vector3f(1, 0, 0)),
                    back.transform(new Vector3f(0, 1, 0)),
                    back.transform(new Vector3f(0, 0, 1)));
        }
    }

    public static void draw(GuiGraphics graphics, int x0, int y0, int x1, int y1, String chosen, WindDef wind) {
        var mc = Minecraft.getInstance();
        String style = WindSkin.draw(chosen);
        boolean object = style.equals("tumbleweed") || style.equals("ally");
        String subject = object ? WindObjects.usable(wind) : null;
        Component note = null;
        if (subject != null && mc.level == null) {
            subject = null;
            note = Component.translatable("screen.guidingwind.workshop.preview.world");
        }
        if (object && subject == null) style = WindSkin.draw("own"); // as in the world: the plain wind
        graphics.fill(x0, y0, x1, y1, Palette.SCENE);
        if (ground == null) ground = grass();
        double time = System.currentTimeMillis() / 1000.0;
        float scale = Math.min(x1 - x0, y1 - y0) / (y1 - y0 < 70 ? 8f : 13f); // closer in the small windows
        graphics.enableScissor(x0, y0, x1, y1);
        graphics.flush();
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate((x0 + x1) / 2f, (y0 + y1) / 2f + scale, 200);
        pose.scale(scale, -scale, scale);
        Look look = Look.at(time);
        pose.mulPose(look.turn);
        pose.translate(-3.5f, -1.5f, -3.5f);
        RenderSystem.enableDepthTest();
        PreviewMeshAccess.draw(ground, pose);
        // The same wind for all: 2 blocks per second, from one side of the patch to the other, then again.
        pace += Mth.clamp(time - last, 0, 0.2) * 2 * wind.speed(); // step by step: the speed can change without a jump
        last = time;
        if (subject != null) drawObjects(graphics, subject, wind, time);
        else if (WindPacks.custom(style))
            note = PreviewParticles.draw(style, pose.last().pose(), look, wind, time, pace);
        else new PreviewSprites(style, wind, time, pace, look).draw(pose.last().pose());
        pose.popPose();
        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
        if (note != null) {
            int w = x1 - x0 - 8;
            graphics.drawWordWrap(mc.font, note, x0 + 4, y1 - 4 - mc.font.wordWrapHeight(note, w), w, Palette.TEXT);
        }
        graphics.disableScissor();
    }

    /** A 7 x 7 patch of grass, two blocks deep. */
    private static VertexBuffer grass() {
        List<Long> voxels = new ArrayList<>();
        long grass = Block.getId(Blocks.GRASS_BLOCK.defaultBlockState());
        long dirt = Block.getId(Blocks.DIRT.defaultBlockState());
        for (int x = 0; x < 7; x++)
            for (int z = 0; z < 7; z++) {
                voxels.add(x | 1L << 8 | (long) z << 16 | grass << 24);
                voxels.add(x | (long) z << 16 | dirt << 24);
            }
        return PreviewMeshAccess.build(voxels);
    }

    /** The object or the creature itself, a few of them one behind the other. */
    private static void drawObjects(GuiGraphics graphics, String subject, WindDef wind, double time) {
        boolean ally = wind.family().equals("ally"), walks = subject.startsWith("gecko:");
        int n = (int) Mth.clamp(Math.round(2 * wind.density()), 1, 4);
        Lighting.setupForEntityInInventory();
        var erd = Minecraft.getInstance().getEntityRenderDispatcher();
        erd.setRenderShadow(false);
        var pose = graphics.pose();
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
    }

    private WindPreview3D() {}
}
