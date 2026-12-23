package com.repit.guidingwind.client;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.repit.guidingwind.network.SoulTrailsPayload;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Spectrogram of a soul lantern: the last passage through its zone drawn as a row of see-through,
 * bluish 3D copies of whoever passed (a player with their own skin, or the mob), from the entry point to
 * the exit point. The oldest copy is the faintest, the most recent the clearest. Nothing is spawned in
 * the world: these are only drawn, cannot be touched, and fade if the lantern stops sending.
 */
public final class SoulGhosts {
    private static final int RGB = 0x8CD9FF; // ghostly blue tint
    private static final float OLDEST = 0.10f, NEWEST = 0.55f;
    private static @Nullable SoulTrailsPayload.Passage passage;
    private static @Nullable LivingEntity body;
    private static String bodyKey = "";
    private static long receivedAt;

    public static void set(BlockPos lantern, List<SoulTrailsPayload.Passage> passages) {
        var next = passages.isEmpty() ? null : passages.get(0);
        var player = Minecraft.getInstance().player;
        String key = next == null
                ? ""
                : next.uuid() + "@" + next.frames().get(next.frames().size() - 1);
        if (player != null && !key.equals(lastKey)) { // a new capture (or none any more)
            player.displayClientMessage(
                    next == null
                            ? Component.translatable("message.guidingwind.lantern_none")
                            : Component.translatable("message.guidingwind.lantern_capture", next.name()),
                    true);
        }
        lastKey = key;
        passage = next;
        receivedAt = System.currentTimeMillis();
    }

    private static String lastKey = "";

    static void forget() {
        passage = null;
        body = null;
        bodyKey = lastKey = "";
    }

    /** RenderLevelStageEvent: draw the ghosts after the translucent blocks. */
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        var current = passage;
        var mc = Minecraft.getInstance();
        if (current == null || mc.level == null || current.frames().isEmpty()) return;
        if (System.currentTimeMillis() - receivedAt > 10_000) { // the lantern went quiet
            passage = null;
            return;
        }
        LivingEntity ghost = body(mc.level, current);
        if (ghost == null
                || !(mc.getEntityRenderDispatcher().getRenderer(ghost) instanceof LivingEntityRenderer<?, ?> renderer))
            return;
        @SuppressWarnings({"unchecked", "rawtypes"})
        var model = (EntityModel) renderer.getModel();
        @SuppressWarnings({"unchecked", "rawtypes"})
        ResourceLocation tex = ((EntityRenderer) renderer).getTextureLocation(ghost);
        Vec3 cam = event.getCamera().getPosition();
        PoseStack pose = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        var vc = buffers.getBuffer(RenderType.entityTranslucent(tex));
        int n = current.frames().size();
        for (int i = 0; i < n; i++) {
            var frame = current.frames().get(i);
            float k = n == 1 ? 1 : i / (float) (n - 1); // 0 = entry (oldest), 1 = exit (most recent)
            int alpha = (int) (255 * (OLDEST + (NEWEST - OLDEST) * k));
            pose.pushPose();
            pose.translate(frame.x() - cam.x, frame.y() - cam.y, frame.z() - cam.z);
            pose.mulPose(Axis.YP.rotationDegrees(180 - frame.yaw()));
            pose.scale(-1, -1, 1);
            pose.translate(0, -1.501, 0);
            setupPose(model, ghost, i);
            model.renderToBuffer(pose, vc, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, (alpha << 24) | RGB);
            pose.popPose();
        }
        buffers.endBatch(RenderType.entityTranslucent(tex));
    }

    /** A different walking step on each frame, so the row reads as a movement. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void setupPose(EntityModel model, LivingEntity ghost, int i) {
        float swing = i * 1.7f;
        model.prepareMobModel(ghost, swing, 0.7f, 0);
        model.setupAnim(ghost, swing, 0.7f, i * 4f, 0, 0);
    }

    /** A client-only body to draw: a remote player (their skin) or the mob type. Never added to the world. */
    private static @Nullable LivingEntity body(ClientLevel level, SoulTrailsPayload.Passage passage) {
        String key = passage.type() + "|" + passage.uuid();
        if (key.equals(bodyKey) && body != null && body.level() == level) return body;
        bodyKey = key;
        body = null;
        try {
            if (passage.type().equals("minecraft:player")) {
                body = new RemotePlayer(level, new GameProfile(passage.uuid(), passage.name()));
            } else {
                EntityType<?> type = BuiltInRegistries.ENTITY_TYPE
                        .getOptional(ResourceLocation.tryParse(passage.type()))
                        .orElse(null);
                if (type != null && type.create(level) instanceof LivingEntity le) body = le;
            }
        } catch (RuntimeException ignored) {
            // a creature that another mod cannot create here: this ghost is not shown
        }
        return body;
    }

    private SoulGhosts() {}
}
