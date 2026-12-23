package com.repit.guidingwind.client.wind;

import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;

/**
 * Draws any creature as a ghost: each layer it asks for is swapped for the see-through entity layer of the same texture,
 * and every vertex is made {@code alpha} transparent. A layer whose texture cannot be read is drawn as is.
 */
public final class GhostBuffers implements MultiBufferSource {
    private static final Map<RenderType, Optional<ResourceLocation>> TEXTURES = new HashMap<>();
    private final MultiBufferSource base;
    private final float alpha;

    public GhostBuffers(MultiBufferSource base, float alpha) {
        this.base = base;
        this.alpha = alpha;
    }

    /** The texture of a render layer (read once by reflection on its state). */
    private static Optional<ResourceLocation> texture(RenderType type) {
        return TEXTURES.computeIfAbsent(type, original -> {
            try {
                var stateField = original.getClass().getDeclaredField("state");
                stateField.setAccessible(true);
                Object state = stateField.get(original);
                var texField = state.getClass().getDeclaredField("textureState");
                texField.setAccessible(true);
                Object shard = texField.get(state);
                var method = RenderStateShard.EmptyTextureStateShard.class.getDeclaredMethod("cutoutTexture");
                method.setAccessible(true);
                @SuppressWarnings("unchecked")
                Optional<ResourceLocation> tex = (Optional<ResourceLocation>) method.invoke(shard);
                return tex;
            } catch (ReflectiveOperationException | RuntimeException e) {
                // no readable texture: the caller draws this part as it is
                return Optional.empty();
            }
        });
    }

    @Override
    public VertexConsumer getBuffer(RenderType type) {
        Optional<ResourceLocation> tex = texture(type);
        VertexConsumer to =
                tex.isPresent() ? base.getBuffer(RenderType.entityTranslucent(tex.get())) : base.getBuffer(type);
        return new Faded(to, alpha);
    }

    /** Passes vertices on with their alpha scaled. */
    private record Faded(VertexConsumer to, float alpha) implements VertexConsumer {
        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            return to.addVertex(x, y, z);
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            return to.setColor(r, g, b, (int) (a * alpha));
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
            int a = (int) ((color >>> 24) * alpha);
            to.addVertex(x, y, z, color & 0xFFFFFF | a << 24, u, v, overlay, light, nx, ny, nz);
        }
    }
}
