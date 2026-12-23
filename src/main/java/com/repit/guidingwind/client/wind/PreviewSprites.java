package com.repit.guidingwind.client.wind;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** The mod's own winds (and Windy's) over the patch of {@link WindPreview3D}: their images, moved as in the world. */
final class PreviewSprites {
    /** Each style, and the particle whose images it shows. */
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

    private final String style;
    private final WindDef wind;
    private final double time, pace;
    private final WindPreview3D.Look look;
    /** A streak of wind, one of Windy's, or footprints. */
    private final boolean streak, windy, print;

    private final List<ResourceLocation> frames;
    private final int count;
    /** A streak's length, how far beyond the patch an image starts and ends, and the whole way it goes, in blocks. */
    private final float length, margin, span;
    /** How much of a streak is seen from here. */
    private final float along;

    PreviewSprites(String style, WindDef wind, double time, double pace, WindPreview3D.Look look) {
        this.style = style;
        this.wind = wind;
        this.time = time;
        this.pace = pace;
        this.look = look;
        windy = style.startsWith("windy");
        streak = PARTICLE.containsKey(style) && (style.startsWith("own") || windy);
        print = style.equals("footprint");
        frames =
                WindPreview3D.framesOf(ResourceLocation.parse(PARTICLE.getOrDefault(style, "guidingwind:wind_streak")));
        count = frames.isEmpty() ? 0 : (int) Mth.clamp(Math.round((streak ? 5 : 8) * wind.density()), 1, 40);
        length = (float) ((windy ? 6.0 : 4.2) * wind.length());
        margin = streak ? length / 2 : 0.5f;
        span = 7 + 2 * margin;
        // Seen along the wind a streak would be a thin line: the guide never puts one there, so it fades here.
        along = streak ? Mth.clamp((Math.abs(look.eye().z) - 0.12f) / 0.2f, 0, 1) : 1;
    }

    void draw(Matrix4f matrix) {
        if (!(Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_PARTICLES)
                instanceof TextureAtlas atlas)) return;
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, TextureAtlas.LOCATION_PARTICLES);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.depthMask(false);
        var buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        for (int i = 0; i < count; i++) sprite(i, atlas, buffer, matrix);
        var mesh = buffer.build();
        if (mesh != null) BufferUploader.drawWithShader(mesh);
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
    }

    private void sprite(int i, TextureAtlas atlas, BufferBuilder buffer, Matrix4f matrix) {
        double phase = Mth.positiveModulo(time / (4.0 * wind.lifetime()) + i * 0.618, 1); // how far into its life
        float x = (float) Mth.positiveModulo(pace + i * span * 0.71, span) - margin,
                z = (float) (0.8 + (i * 2.17) % 5.4);
        int argb = color(x, phase);
        var image = atlas.getSprite(frames.get(Mth.clamp(face(i, phase), 0, frames.size() - 1)));
        float u0 = image.getU0(), u1 = image.getU1(), v0 = image.getV0(), v1 = image.getV1();
        Vector3f right = look.right(), up = look.up(), place;
        float w, h;
        if (print) { // prints lying on the grass, one step after the other
            w = h = (float) (0.35 * wind.length());
            place = new Vector3f(0.5f + i * 6f / count, 2.02f, 3.5f + (i % 2 == 0 ? 0.45f : -0.45f));
            quad(buffer, matrix, place, new Vector3f(1, 0, 0), new Vector3f(0, 0, 1), w, h, u0, v0, u1, v1, argb);
            return;
        }
        if (streak) {
            right = new Vector3f(1, 0, 0);
            // Leaning to the viewer, but standing up as the view comes along the wind (never on its side).
            up = new Vector3f(0, 1, -look.eye().y * look.eye().z).normalize();
            w = length / 2;
            h = w * (windy ? 1 : 0.5f);
            place = new Vector3f(x, 3.0f + (i % 3) * 0.6f, z);
        } else if (style.equals("mist")) {
            w = h = (float) (1.1 * wind.length());
            place = new Vector3f(x, 2.5f, z);
        } else if (style.equals("dust_ball")) {
            w = h = (float) (0.35 * wind.length());
            place = new Vector3f(x, 2 + h, z);
        } else {
            w = h = (float) (0.32 * wind.length());
            place = new Vector3f(x, (float) (2.9 + (i % 3) * 0.5 + 0.2 * Math.sin(time * 2 + i)), z);
        }
        quad(buffer, matrix, place, right, up, w, h, u0, v1, u1, v0, argb);
    }

    /** The tint of the wind, fading at both ends of its life and of the patch. */
    private int color(float x, double phase) {
        float glow = 0.8f + 0.2f * wind.light() / 15f; // a wind that glows is a little brighter
        double alpha = Math.min(1, 0.95 * wind.opacity())
                * along
                * Mth.clamp(Math.min(phase / 0.06, (1 - phase) / 0.08), 0, 1)
                * (print ? 1 : Mth.clamp(Math.min(x + margin, span - margin - x) / 0.8, 0, 1));
        return (int) (255 * alpha) << 24
                | channel(glow, wind.tint() >> 16) << 16
                | channel(glow, wind.tint() >> 8) << 8
                | channel(glow, wind.tint());
    }

    /** The image of this moment, played as in the world. */
    private int face(int i, double phase) {
        int all = frames.size();
        if (streak) {
            int each = windy ? 31 : 32, kinds = Math.max(1, all / each);
            return i % kinds * each + (int) (phase * each);
        }
        return switch (style) {
            case "firefly" -> (int) (time * 7 + i) % all;
            case "bubble" -> phase < 0.93 ? 0 : 1 + (int) ((phase - 0.93) / 0.07 * (all - 1));
            case "dust_ball" -> (int) ((pace + i) / 0.25) % all;
            case "mist" -> (int) (time * 20 / 12 + i) % all;
            default -> (int) (phase * all);
        };
    }

    /** One colour channel of the tint, at this brightness. */
    private static int channel(float own, int tint) {
        return (int) (Mth.clamp(own, 0, 1) * (tint & 255));
    }

    /** An image around this place, {@code w} and {@code h} being half its size along {@code right} and {@code up}. */
    private static void quad(
            BufferBuilder buffer,
            Matrix4f matrix,
            Vector3f place,
            Vector3f right,
            Vector3f up,
            float w,
            float h,
            float u0,
            float v0,
            float u1,
            float v1,
            int argb) {
        Vector3f a = corner(place, right, up, -w, -h), b = corner(place, right, up, w, -h);
        Vector3f c = corner(place, right, up, w, h), d = corner(place, right, up, -w, h);
        buffer.addVertex(matrix, a.x, a.y, a.z).setUv(u0, v0).setColor(argb);
        buffer.addVertex(matrix, b.x, b.y, b.z).setUv(u1, v0).setColor(argb);
        buffer.addVertex(matrix, c.x, c.y, c.z).setUv(u1, v1).setColor(argb);
        buffer.addVertex(matrix, d.x, d.y, d.z).setUv(u0, v1).setColor(argb);
        // back face too: the band is seen from both sides as the scene turns
        buffer.addVertex(matrix, d.x, d.y, d.z).setUv(u0, v1).setColor(argb);
        buffer.addVertex(matrix, c.x, c.y, c.z).setUv(u1, v1).setColor(argb);
        buffer.addVertex(matrix, b.x, b.y, b.z).setUv(u1, v0).setColor(argb);
        buffer.addVertex(matrix, a.x, a.y, a.z).setUv(u0, v0).setColor(argb);
    }

    private static Vector3f corner(Vector3f place, Vector3f right, Vector3f up, float w, float h) {
        return new Vector3f(
                place.x + right.x * w + up.x * h, place.y + right.y * w + up.y * h, place.z + right.z * w + up.z * h);
    }
}
