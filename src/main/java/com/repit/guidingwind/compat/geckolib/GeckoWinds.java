package com.repit.guidingwind.compat.geckolib;

import com.mojang.blaze3d.vertex.PoseStack;
import com.repit.guidingwind.GuidingWind;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import software.bernie.geckolib.animatable.GeoAnimatable;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.PlayState;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.cache.GeckoLibCache;
import software.bernie.geckolib.model.GeoModel;
import software.bernie.geckolib.renderer.GeoObjectRenderer;
import software.bernie.geckolib.util.GeckoLibUtil;
import software.bernie.geckolib.util.RenderUtil;

/**
 * GeckoLib models for the 3D and ally winds of the wind packs. The only class that touches GeckoLib: callers check that
 * the mod is loaded first, so the game runs the same without it.
 * <p>
 * A model {@code <namespace>:<path>[@animation]} is read from the pack's {@code geo/<path>.geo.json},
 * {@code animations/<path>.animation.json} (optional) and {@code textures/<path>.png}. The named animation loops, or the
 * file's first one.
 */
public final class GeckoWinds {
    private static final Map<String, Wind> WINDS = new HashMap<>();
    private static final Set<String> BROKEN = new HashSet<>();

    /** Resources reloaded: forget the models (and give the broken ones another chance). */
    public static void clear() {
        WINDS.clear();
        GUIDES.clear();
        BROKEN.clear();
    }

    /** The models whose files follow our layout (shape and texture of the same name). */
    public static List<String> ids() {
        try {
            return GeckoLibCache.getBakedModels().keySet().stream()
                    .filter(k -> k.getPath().startsWith("geo/") && k.getPath().endsWith(".geo.json"))
                    .map(k -> k.getNamespace() + ":"
                            + k.getPath().substring(4, k.getPath().length() - 9))
                    .filter(GeckoWinds::has)
                    .toList();
        } catch (LinkageError e) { // another GeckoLib: its models are not offered
            changed(e);
            return List.of();
        }
    }

    private static boolean told;

    private static void changed(LinkageError e) {
        if (!told) GuidingWind.LOGGER.warn("GeckoLib models disabled (another version?)", e);
        told = true;
    }

    /** True if this model can be drawn now: its shape is loaded and its texture exists. */
    public static boolean has(String id) {
        if (BROKEN.contains(id)) return false;
        if (WINDS.containsKey(id)) return true;
        try {
            return load(id);
        } catch (LinkageError e) {
            changed(e);
            return false;
        }
    }

    private static boolean load(String id) {
        Wind wind = Wind.of(id);
        if (wind == null
                || !GeckoLibCache.getBakedModels().containsKey(wind.geo)
                || Minecraft.getInstance()
                        .getResourceManager()
                        .getResource(wind.texture)
                        .isEmpty()) return false;
        WINDS.put(id, wind);
        return true;
    }

    private static final Map<String, Wind> GUIDES = new HashMap<>();

    /** A guide's model, with the animation of what it does now ({@code names}: the pack's own names), at this pace. */
    public static void renderGuide(
            String id,
            String motion,
            double pace,
            Map<String, String> names,
            PoseStack pose,
            MultiBufferSource buffers,
            int light,
            float partialTick) {
        if (!has(id)) return;
        Wind wind = GUIDES.computeIfAbsent(id, Wind::of);
        wind.motion = motion;
        wind.pace = pace;
        wind.names = names;
        draw(id, wind, pose, buffers, light, partialTick);
    }

    /** The model can be drawn but nothing makes it walk. */
    public static boolean still(String id) {
        if (!has(id)) return false;
        Wind wind = GUIDES.computeIfAbsent(id, Wind::of);
        if (wind == null) return false;
        var baked = GeckoLibCache.getBakedAnimations().get(wind.animations());
        return baked == null || baked.animations().isEmpty();
    }

    /** Draws the model with its feet at the pose's origin. A model that fails is dropped until the next reload. */
    public static void render(String id, PoseStack pose, MultiBufferSource buffers, int light, float partialTick) {
        Wind w = WINDS.get(id);
        if (w == null && (!has(id) || (w = WINDS.get(id)) == null)) return;
        draw(id, w, pose, buffers, light, partialTick);
    }

    private static void draw(
            String id, Wind wind, PoseStack pose, MultiBufferSource buffers, int light, float partialTick) {
        PoseStack own = new PoseStack(); // a copy: a failure halfway cannot unbalance the caller's
        own.last().pose().set(pose.last().pose());
        own.last().normal().set(pose.last().normal());
        own.translate(-0.5f, -0.51f, -0.5f); // GeckoLib centres objects on a block
        try {
            wind.renderer.render(own, wind, buffers, null, null, light, partialTick);
        } catch (RuntimeException | LinkageError e) {
            WINDS.remove(id);
            BROKEN.add(id);
            GuidingWind.LOGGER.warn("Wind pack: GeckoLib model {} cannot be drawn, its fallback is used", id, e);
        }
    }

    private static final class Wind implements GeoAnimatable {
        final ResourceLocation geo, animations, texture;
        final @Nullable String animation;
        final GeoObjectRenderer<Wind> renderer = new GeoObjectRenderer<>(new Files());
        private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
        private @Nullable String playing;
        private @Nullable RawAnimation loop;
        /** A guide: what it does now, how fast, and the pack's names for its animations. */
        private @Nullable String motion;

        private double pace = 1;
        private Map<String, String> names = Map.of();
        private final Map<String, String> found = new HashMap<>();

        /** The animation of a motion: the pack's, GeckoLib's usual name, one that contains the word, a close motion, else the first. */
        private String find(Map<String, ?> all, String message) {
            String own = names.get(message);
            if (own != null && all.containsKey(own)) return own;
            for (String word :
                    switch (message) {
                        case "run" -> new String[] {"run", "walk"};
                        case "swim" -> new String[] {"swim", "walk"};
                        case "glide" -> new String[] {"glide", "fly", "hover", "walk"};
                        case "jump" -> new String[] {"jump", "walk"};
                        case "idle" -> new String[] {"idle", "stand", "living"};
                        default -> new String[] {message, "walk"};
                    }) {
                for (String k : new String[] {"move." + word, "misc." + word, word}) if (all.containsKey(k)) return k;
                for (String k : all.keySet()) if (k.toLowerCase(Locale.ROOT).contains(word)) return k;
            }
            return all.keySet().iterator().next();
        }

        private Wind(ResourceLocation path, @Nullable String animation) {
            this.geo = path.withPath(p -> "geo/" + p + ".geo.json");
            this.animations = path.withPath(p -> "animations/" + p + ".animation.json");
            this.texture = path.withPath(p -> "textures/" + p + ".png");
            this.animation = animation;
        }

        static @Nullable Wind of(String id) {
            int at = id.indexOf('@');
            ResourceLocation path = ResourceLocation.tryParse(at < 0 ? id : id.substring(0, at));
            return path == null ? null : new Wind(path, at < 0 ? null : id.substring(at + 1));
        }

        private @Nullable ResourceLocation file;

        /** Its animation file: the one of the same name, else one whose name holds the model's (or the other way round) in the same pack. */
        ResourceLocation animations() {
            if (file != null) return file;
            var all = GeckoLibCache.getBakedAnimations();
            file = animations;
            if (all.containsKey(animations)) return file;
            String mine = plain(geo);
            for (ResourceLocation a : all.keySet())
                if (a.getNamespace().equals(geo.getNamespace()) && (plain(a).contains(mine) || mine.contains(plain(a))))
                    file = a;
            return file;
        }

        private static String plain(ResourceLocation l) {
            String p = l.getPath();
            return p.substring(p.lastIndexOf('/') + 1)
                    .replaceAll("\\.(geo|animation)?\\.?json$", "")
                    .replaceAll("[._-]?(animations?|anims?|geo|model)$", "");
        }

        /** The animation to loop, or null (no file, or not that name): the model then stands still. */
        private @Nullable String pick() {
            var baked = GeckoLibCache.getBakedAnimations().get(animations());
            if (baked == null || baked.animations().isEmpty()) return null;
            if (motion != null && animation == null)
                return found.computeIfAbsent(motion, m -> find(baked.animations(), m));
            if (animation != null) return baked.animations().containsKey(animation) ? animation : null;
            return baked.animations().keySet().iterator().next();
        }

        @Override
        public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
            controllers.add(new AnimationController<>(this, "wind", 5, state -> {
                if (motion != null) state.getController().setAnimationSpeed(pace);
                String name = pick();
                if (name == null) return PlayState.STOP;
                if (!name.equals(playing)) {
                    playing = name;
                    loop = RawAnimation.begin().thenLoop(name);
                }
                return state.setAndContinue(loop);
            }));
        }

        @Override
        public AnimatableInstanceCache getAnimatableInstanceCache() {
            return cache;
        }

        @Override
        public double getTick(Object object) {
            return RenderUtil.getCurrentTick(); // follows the frames, not the ticks: smooth
        }
    }

    /** Where the files of a wind are. */
    private static final class Files extends GeoModel<Wind> {
        @Override
        public ResourceLocation getModelResource(Wind w) {
            return w.geo;
        }

        @Override
        public ResourceLocation getTextureResource(Wind w) {
            return w.texture;
        }

        @Override
        public ResourceLocation getAnimationResource(Wind w) {
            return w.animations();
        }
    }

    private GeckoWinds() {}
}
