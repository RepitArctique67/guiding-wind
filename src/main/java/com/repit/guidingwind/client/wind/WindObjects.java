package com.repit.guidingwind.client.wind;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.client.SafeDraw;
import com.repit.guidingwind.compat.geckolib.GeckoWinds;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;

/**
 * The 3D families of the wind packs, drawn in the world (client side only, never interactable):
 * <ul>
 *   <li>model: a block or item (any mod's id) tumbling along the ground toward the target, like a tumbleweed;</li>
 *   <li>ally: a creature's model (any mod's id) floating ahead toward the target, bobbing gently.</li>
 * </ul>
 * The pack's {@code subject} says what to draw, as a list of choices separated by {@code |}; the first one that can be
 * drawn here is used: {@code gecko:<id>[@animation]} (a GeckoLib model, only with that mod), {@code model:<id>,<id>...}
 * (Blockbench block models played as frames), or the id of a creature, block or item. None: the plain wind blows instead.
 * A handful at most, moved each tick, drawn after the particles.
 */
@EventBusSubscriber(modid = GuidingWind.MODID, value = Dist.CLIENT)
public final class WindObjects {
    private static final int MAX = 6;
    private static final List<Obj> LIVE = new ArrayList<>();
    private static final Map<ResourceLocation, Entity> GHOSTS = new HashMap<>();
    private static ClientLevel world;
    private static final boolean GECKO = ModList.get().isLoaded("geckolib"); // checked before any use of GeckoWinds

    private static final class Obj {
        final boolean ally;
        final String subject;
        final WindDef def;
        Vec3 pos, prev, vel;
        int age, life;
        float spin, spinO;

        Obj(boolean ally, String subject, WindDef def, Vec3 pos, Vec3 vel, int life) {
            this.ally = ally;
            this.subject = subject;
            this.def = def;
            this.pos = this.prev = pos;
            this.vel = vel;
            this.life = life;
        }
    }

    public static int live() {
        return LIVE.size();
    }

    /** Resources reloaded: the GeckoLib models are read again. */
    static void reloaded() {
        LIVE.removeIf(o -> usable(o.def) == null);
        if (GECKO) GeckoWinds.clear();
    }

    /** The first choice of a subject that can be drawn here, or null. */
    public static String usable(WindDef wind) {
        for (String choice : wind.subject().split("\\|")) {
            String subject = choice.trim();
            if (SafeDraw.failed(subject)) continue;
            if (subject.startsWith("gecko:")) {
                if (GECKO && GeckoWinds.has(subject.substring(6))) return subject;
            } else if (subject.startsWith("model:")) {
                if (frame(subject, 0) != null) return subject;
            } else {
                ResourceLocation id = ResourceLocation.tryParse(subject);
                if (id != null
                        && !subject.isEmpty()
                        && (wind.family().equals("ally") && BuiltInRegistries.ENTITY_TYPE.containsKey(id)
                                || BuiltInRegistries.BLOCK.containsKey(id)
                                || BuiltInRegistries.ITEM.containsKey(id))) return subject;
            }
        }
        return null;
    }

    /** The floor near this height (in a cave as outdoors), or the water's surface. */
    private static double floor(ClientLevel level, double x, double y, double z) {
        var cursor = new BlockPos.MutableBlockPos();
        for (int by = (int) Math.floor(y + 1.5); by > y - 24; by--) {
            cursor.set((int) Math.floor(x), by, (int) Math.floor(z));
            var state = level.getBlockState(cursor);
            if (state.is(BlockTags.LEAVES)) continue;
            if (!state.getFluidState().isEmpty()) return by + 0.9;
            var shape = state.getCollisionShape(level, cursor);
            if (!shape.isEmpty()) return by + shape.max(Direction.Axis.Y);
        }
        return y;
    }

    /** The imported models: Blockbench's, and those of GeckoLib that have their texture. */
    public static List<String> models() {
        List<String> out = new ArrayList<>();
        Minecraft.getInstance()
                .getResourceManager()
                .listResources("models/guidingwind", p -> p.getPath().endsWith(".json"))
                .keySet()
                .forEach(f -> out.add("model:" + f.getNamespace() + ":"
                        + f.getPath().substring("models/".length(), f.getPath().length() - 5)));
        if (GECKO) GeckoWinds.ids().forEach(i -> out.add("gecko:" + i));
        Collections.sort(out);
        return out;
    }

    /** True if this wind has something to draw here (else the plain wind should blow). */
    static boolean drawable(String style) {
        return usable(WindPacks.of(style)) != null;
    }

    /** The imported Blockbench model to show at this age ({@code model:a,b,c}: one after the other), or null if missing. */
    private static BakedModel frame(String subject, int age) {
        String[] frames = subject.substring(6).split(",");
        if (frames.length == 0) return null; // only commas
        ResourceLocation rl = ResourceLocation.tryParse(frames[(age / 4) % frames.length].trim());
        if (rl == null) return null;
        var models = Minecraft.getInstance().getModelManager();
        var model = models.getModel(ModelResourceLocation.standalone(rl));
        return model == models.getMissingModel() ? null : model;
    }

    /** One more object of this wind at {@code pos}, heading along {@code dir} (unit, horizontal). */
    public static void spawn(String style, Vec3 pos, Vec3 dir) {
        if (LIVE.size() >= MAX) return;
        WindDef wind = WindPacks.of(style);
        String id = usable(wind);
        if (id == null) return;
        boolean ally = wind.family().equals("ally");
        double sp = (ally ? 0.12 : 0.16) * wind.speed();
        LIVE.add(new Obj(ally, id, wind, pos, dir.scale(sp), (int) ((ally ? 160 : 120) * wind.lifetime())));
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        var level = Minecraft.getInstance().level;
        if (level != world) { // another world: nothing of the last one is kept
            world = level;
            LIVE.clear();
            GHOSTS.clear();
        }
        if (level == null) return;
        for (Iterator<Obj> it = LIVE.iterator(); it.hasNext(); ) {
            Obj object = it.next();
            object.prev = object.pos;
            object.spinO = object.spin;
            if (++object.age > object.life) {
                it.remove();
                continue;
            }
            Vec3 next = object.pos.add(object.vel);
            if (object.ally) { // float ahead, about 1.5 blocks over the ground, bobbing
                double ground = floor(level, next.x, object.pos.y, next.z);
                double y = Math.max(ground + 1.5, next.y - 0.05) + Math.sin(object.age * 0.15) * 0.04;
                object.pos = new Vec3(next.x, object.pos.y + (y - object.pos.y) * 0.2, next.z);
            } else { // roll on the ground, hopping a little over bumps
                double ground = floor(level, next.x, object.pos.y, next.z);
                boolean walks = object.subject.startsWith("gecko:"); // its own animation moves it: no roll, no hop
                double lift = walks ? 0 : 0.3 + Math.abs(Math.sin(object.age * 0.25)) * 0.35;
                object.pos = new Vec3(next.x, object.pos.y + (ground + lift - object.pos.y) * 0.4, next.z);
                object.spin += (float) (object.vel.length() * 60);
            }
        }
    }

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || LIVE.isEmpty()) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null) return;
        float pt = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        Vec3 cam = event.getCamera().getPosition();
        PoseStack pose = event.getPoseStack();
        var buffers = mc.renderBuffers().bufferSource();
        for (Obj object : LIVE) {
            Vec3 place = object.prev.lerp(object.pos, pt);
            int light = LevelRenderer.getLightColor(mc.level, BlockPos.containing(place));
            if (object.def.light() >= 15) light = LightTexture.FULL_BRIGHT;
            float fade = Math.min(1, Math.min(object.age / 10f, (object.life - object.age) / 10f));
            float s = (float) (object.def.length() * fade);
            pose.pushPose();
            pose.translate(place.x - cam.x, place.y - cam.y, place.z - cam.z);
            draw(
                    object.subject,
                    object.ally,
                    object.def,
                    object.vel.x,
                    object.vel.z,
                    object.spinO + (object.spin - object.spinO) * pt,
                    object.age,
                    pt,
                    s,
                    fade,
                    light,
                    pose,
                    buffers);
            pose.popPose();
        }
        buffers.endBatch();
    }

    /** One of them where the pose stands, heading along (dx, dz): in the world and in the workshop's window. */
    public static void draw(
            String subject,
            boolean ally,
            WindDef def,
            double dx,
            double dz,
            float spin,
            int age,
            float pt,
            float size,
            float fade,
            int light,
            PoseStack pose,
            MultiBufferSource.BufferSource buffers) {
        if (SafeDraw.failed(subject)) return;
        SafeDraw.draw(pose, subject, () -> {
            // An ally is a ghost: see-through.
            MultiBufferSource look =
                    ally ? new GhostBuffers(buffers, 0.45f * fade * (float) Math.min(1, def.opacity())) : buffers;
            float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
            // animated GeckoLib model, facing its way (front = north, as in Blockbench)
            if (subject.startsWith("gecko:")) {
                pose.mulPose(Axis.YP.rotationDegrees(180 - yaw));
                pose.scale(size, size, size);
                GeckoWinds.render(subject.substring(6), pose, look, light, pt);
                return;
            }
            ResourceLocation id = subject.startsWith("model:") ? null : ResourceLocation.tryParse(subject);
            if (ally && id != null && BuiltInRegistries.ENTITY_TYPE.containsKey(id)) {
                drawGhost(id, yaw, age, pt, size, light, pose, look);
                return;
            }
            pose.mulPose(Axis.YP.rotationDegrees((float) Math.toDegrees(Math.atan2(dx, dz))));
            pose.mulPose(Axis.XP.rotationDegrees(spin));
            pose.scale(size * 0.8f, size * 0.8f, size * 0.8f);
            if (subject.startsWith("model:")) drawModel(frame(subject, age), light, pose, look);
            else drawBlockOrItem(id, light, pose, look);
        });
    }

    /** A creature of any mod, made once and kept as long as the world is the same. */
    private static void drawGhost(
            ResourceLocation id,
            float yaw,
            int age,
            float pt,
            float size,
            int light,
            PoseStack pose,
            MultiBufferSource look) {
        var mc = Minecraft.getInstance();
        Entity ghost = GHOSTS.get(id);
        if (ghost == null || ghost.level() != mc.level)
            GHOSTS.put(id, ghost = BuiltInRegistries.ENTITY_TYPE.get(id).create(mc.level));
        if (ghost == null) return;
        ghost.setYRot(yaw);
        if (ghost instanceof LivingEntity le) {
            le.yBodyRot = le.yBodyRotO = le.yHeadRot = le.yHeadRotO = yaw;
        }
        ghost.tickCount = age;
        pose.scale(size, size, size);
        mc.getEntityRenderDispatcher().render(ghost, 0, 0, 0, yaw, pt, pose, look, light);
    }

    /** An imported Blockbench model; several (comma-separated) play as frames. */
    private static void drawModel(@Nullable BakedModel model, int light, PoseStack pose, MultiBufferSource look) {
        if (model == null) return;
        pose.translate(-0.5, -0.5, -0.5);
        Minecraft.getInstance()
                .getBlockRenderer()
                .getModelRenderer()
                .renderModel(
                        pose.last(),
                        look.getBuffer(Sheets.cutoutBlockSheet()),
                        null,
                        model,
                        1,
                        1,
                        1,
                        light,
                        OverlayTexture.NO_OVERLAY);
    }

    private static void drawBlockOrItem(
            @Nullable ResourceLocation id, int light, PoseStack pose, MultiBufferSource look) {
        var mc = Minecraft.getInstance();
        var block = BuiltInRegistries.BLOCK.getOptional(id);
        if (block.isPresent() && block.get() != Blocks.AIR) {
            pose.translate(-0.5, -0.5, -0.5);
            mc.getBlockRenderer()
                    .renderSingleBlock(block.get().defaultBlockState(), pose, look, light, OverlayTexture.NO_OVERLAY);
            return;
        }
        var item = BuiltInRegistries.ITEM.getOptional(id);
        if (item.isPresent())
            mc.getItemRenderer()
                    .renderStatic(
                            new ItemStack(item.get()),
                            ItemDisplayContext.GROUND,
                            light,
                            OverlayTexture.NO_OVERLAY,
                            pose,
                            look,
                            mc.level,
                            0);
    }

    private WindObjects() {}
}
