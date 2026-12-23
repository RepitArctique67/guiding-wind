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
    public static String usable(WindDef d) {
        for (String choice : d.subject().split("\\|")) {
            String s = choice.trim();
            if (SafeDraw.failed(s)) continue;
            if (s.startsWith("gecko:")) {
                if (GECKO && GeckoWinds.has(s.substring(6))) return s;
            } else if (s.startsWith("model:")) {
                if (frame(s, 0) != null) return s;
            } else {
                ResourceLocation id = ResourceLocation.tryParse(s);
                if (id != null
                        && !s.isEmpty()
                        && (d.family().equals("ally") && BuiltInRegistries.ENTITY_TYPE.containsKey(id)
                                || BuiltInRegistries.BLOCK.containsKey(id)
                                || BuiltInRegistries.ITEM.containsKey(id))) return s;
            }
        }
        return null;
    }

    /** The floor near this height (in a cave as outdoors), or the water's surface. */
    private static double floor(ClientLevel level, double x, double y, double z) {
        var m = new BlockPos.MutableBlockPos();
        for (int by = (int) Math.floor(y + 1.5); by > y - 24; by--) {
            m.set((int) Math.floor(x), by, (int) Math.floor(z));
            var s = level.getBlockState(m);
            if (s.is(BlockTags.LEAVES)) continue;
            if (!s.getFluidState().isEmpty()) return by + 0.9;
            var shape = s.getCollisionShape(level, m);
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
        WindDef d = WindPacks.of(style);
        String id = usable(d);
        if (id == null) return;
        boolean ally = d.family().equals("ally");
        double sp = (ally ? 0.12 : 0.16) * d.speed();
        LIVE.add(new Obj(ally, id, d, pos, dir.scale(sp), (int) ((ally ? 160 : 120) * d.lifetime())));
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post e) {
        var level = Minecraft.getInstance().level;
        if (level != world) { // another world: nothing of the last one is kept
            world = level;
            LIVE.clear();
            GHOSTS.clear();
        }
        if (level == null) return;
        for (Iterator<Obj> it = LIVE.iterator(); it.hasNext(); ) {
            Obj o = it.next();
            o.prev = o.pos;
            o.spinO = o.spin;
            if (++o.age > o.life) {
                it.remove();
                continue;
            }
            Vec3 next = o.pos.add(o.vel);
            if (o.ally) { // float ahead, about 1.5 blocks over the ground, bobbing
                double ground = floor(level, next.x, o.pos.y, next.z);
                double y = Math.max(ground + 1.5, next.y - 0.05) + Math.sin(o.age * 0.15) * 0.04;
                o.pos = new Vec3(next.x, o.pos.y + (y - o.pos.y) * 0.2, next.z);
            } else { // roll on the ground, hopping a little over bumps
                double ground = floor(level, next.x, o.pos.y, next.z);
                boolean walks = o.subject.startsWith("gecko:"); // its own animation moves it: no roll, no hop
                double lift = walks ? 0 : 0.3 + Math.abs(Math.sin(o.age * 0.25)) * 0.35;
                o.pos = new Vec3(next.x, o.pos.y + (ground + lift - o.pos.y) * 0.4, next.z);
                o.spin += (float) (o.vel.length() * 60);
            }
        }
    }

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent e) {
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || LIVE.isEmpty()) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null) return;
        float pt = e.getPartialTick().getGameTimeDeltaPartialTick(false);
        Vec3 cam = e.getCamera().getPosition();
        PoseStack pose = e.getPoseStack();
        var buffers = mc.renderBuffers().bufferSource();
        for (Obj o : LIVE) {
            Vec3 p = o.prev.lerp(o.pos, pt);
            int light = LevelRenderer.getLightColor(mc.level, BlockPos.containing(p));
            if (o.def.light() >= 15) light = 0xF000F0;
            float fade = Math.min(1, Math.min(o.age / 10f, (o.life - o.age) / 10f));
            float s = (float) (o.def.length() * fade);
            pose.pushPose();
            pose.translate(p.x - cam.x, p.y - cam.y, p.z - cam.z);
            draw(
                    o.subject,
                    o.ally,
                    o.def,
                    o.vel.x,
                    o.vel.z,
                    o.spinO + (o.spin - o.spinO) * pt,
                    o.age,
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
            float s,
            float fade,
            int light,
            PoseStack pose,
            MultiBufferSource.BufferSource buffers) {
        var mc = Minecraft.getInstance();
        if (SafeDraw.failed(subject)) return;
        SafeDraw.draw(pose, subject, () -> {
            float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
            // An ally is a ghost: see-through.
            MultiBufferSource look =
                    ally ? new GhostBuffers(buffers, 0.45f * fade * (float) Math.min(1, def.opacity())) : buffers;
            ResourceLocation id0 = subject.startsWith("gecko:") || subject.startsWith("model:")
                    ? null
                    : ResourceLocation.tryParse(subject);
            if (subject.startsWith(
                    "gecko:")) { // animated GeckoLib model, facing its way (front = north, as in Blockbench)
                pose.mulPose(Axis.YP.rotationDegrees(180 - yaw));
                pose.scale(s, s, s);
                GeckoWinds.render(subject.substring(6), pose, look, light, pt);
            } else if (ally && id0 != null && BuiltInRegistries.ENTITY_TYPE.containsKey(id0)) {
                Entity ghost = GHOSTS.get(id0);
                if (ghost == null || ghost.level() != mc.level)
                    GHOSTS.put(
                            id0, ghost = BuiltInRegistries.ENTITY_TYPE.get(id0).create(mc.level));
                if (ghost != null) {
                    ghost.setYRot(yaw);
                    if (ghost instanceof LivingEntity le) {
                        le.yBodyRot = le.yBodyRotO = le.yHeadRot = le.yHeadRotO = yaw;
                    }
                    ghost.tickCount = age;
                    pose.scale(s, s, s);
                    mc.getEntityRenderDispatcher().render(ghost, 0, 0, 0, yaw, pt, pose, look, light);
                }
            } else {
                pose.mulPose(Axis.YP.rotationDegrees((float) Math.toDegrees(Math.atan2(dx, dz))));
                pose.mulPose(Axis.XP.rotationDegrees(spin));
                pose.scale(s * 0.8f, s * 0.8f, s * 0.8f);
                var block = BuiltInRegistries.BLOCK.getOptional(id0);
                if (subject.startsWith(
                        "model:")) { // an imported Blockbench model; several (comma-separated) play as frames
                    var model = frame(subject, age);
                    if (model != null) {
                        pose.translate(-0.5, -0.5, -0.5);
                        mc.getBlockRenderer()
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
                } else if (block.isPresent() && block.get() != Blocks.AIR) {
                    pose.translate(-0.5, -0.5, -0.5);
                    mc.getBlockRenderer()
                            .renderSingleBlock(
                                    block.get().defaultBlockState(), pose, look, light, OverlayTexture.NO_OVERLAY);
                } else {
                    var item = BuiltInRegistries.ITEM.getOptional(id0);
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
            }
        });
    }

    private WindObjects() {}
}
