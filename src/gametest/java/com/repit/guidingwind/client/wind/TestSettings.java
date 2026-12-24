package com.repit.guidingwind.client.wind;

import static io.github.peterbax117.modtestharness.client.ClientTestContext.check;

import com.electronwill.nightconfig.core.UnmodifiableConfig;
import com.electronwill.nightconfig.core.file.FileWatcher;
import com.repit.guidingwind.client.ClientConfig;
import com.repit.guidingwind.client.GuideAccess;
import com.repit.guidingwind.client.GuideDef;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * The player's settings during a test: the same before each step ({@link #known}), what a click changed
 * ({@link #changes}), and as they were once the test is over ({@link #close}).
 */
public final class TestSettings implements AutoCloseable {
    /** A mix of particles, a guide saved by the player, a poster. */
    public static final String MIX = "custom", SAVED = "guidingwind:test_guide", POSTER = "test";

    private final Map<ModConfigSpec.ConfigValue<?>, Object> kept = values();
    /** Who leads in each kind of place, and the wind there (null: automatic). */
    private final Map<String, String> guides = new HashMap<>(), winds = new HashMap<>();

    public TestSettings() {
        // the screens save the settings: the game must not read the file again in the middle of the test
        FileWatcher.defaultInstance().removeWatch(FMLPaths.CONFIGDIR.get().resolve("guidingwind-client.toml"));
        for (String p : WindPacks.PLACES) {
            guides.put(p, GuideDef.chosenFor(p));
            winds.put(p, WindPacks.chosen(p));
        }
    }

    /** No screen, the player's settings, one saved guide and one poster. */
    public void known() {
        restore();
        ClientConfig.GUIDE_MOVES.set("walk,fly");
        check(WindFolder.saveGuide("test_guide", "Test guide", GuideDef.mine("minecraft:fox")), "no guide saved");
        CompoundTag poster = new CompoundTag();
        poster.putString("key", POSTER);
        poster.putString("id", "minecraft:fox");
        poster.putString("name", "Test poster");
        poster.putString("places", "outdoor,cave");
        GuideAccess.set(List.of(poster), List.of("minecraft:fox"), List.of(), true);
    }

    private void restore() {
        Minecraft.getInstance().setScreen(null);
        kept.forEach(TestSettings::put);
        guides.forEach(GuideDef::chooseFor);
        winds.forEach(WindPacks::choose);
        for (String s : WindPacks.customs()) WindPacks.forget(s);
        WindPacks.reset("own");
        WindTest.debug = false;
        WindWorkshopScreen.advanced = false;
        for (String id : List.of(SAVED, "guidingwind:fox_guide", "guidingwind:wolf_guide"))
            if (WindFolder.ownGuide(id)) WindFolder.deleteGuide(id);
    }

    @Override
    public void close() {
        restore();
        GuideAccess.set(List.of(), List.of("minecraft:fox"), List.of(), true);
    }

    public static void mix(String... particles) {
        WindPacks.tweak(WindDef.neutral(MIX).withName("Test mix").withParticles(List.of(particles)));
    }

    /** The settings now, to give to {@link #changes} after a click. */
    public record State(Map<ModConfigSpec.ConfigValue<?>, Object> values, String mixes) {}

    public static State state() {
        return new State(values(), mixes());
    }

    /** What is different now, one setting per line. */
    public static String changes(State before) {
        StringBuilder out = new StringBuilder();
        values().forEach((setting, v) -> {
            if (!Objects.equals(v, before.values.get(setting)))
                out.append("  ")
                        .append(String.join(".", setting.getPath()))
                        .append(" = ")
                        .append(v)
                        .append('\n');
        });
        if (!mixes().equals(before.mixes)) out.append("  ").append(mixes()).append('\n');
        return out.toString();
    }

    @SuppressWarnings("unchecked")
    private static <T> void put(ModConfigSpec.ConfigValue<T> setting, Object value) {
        setting.set((T) value);
    }

    private static Map<ModConfigSpec.ConfigValue<?>, Object> values() {
        Map<ModConfigSpec.ConfigValue<?>, Object> out = new LinkedHashMap<>();
        collect(ClientConfig.SPEC.getValues(), out);
        return out;
    }

    private static void collect(UnmodifiableConfig level, Map<ModConfigSpec.ConfigValue<?>, Object> out) {
        for (var e : level.entrySet()) {
            Object v = e.getRawValue();
            if (v instanceof ModConfigSpec.ConfigValue<?> setting) out.put(setting, setting.get());
            else if (v instanceof UnmodifiableConfig below) collect(below, out);
        }
    }

    private static String mixes() {
        StringBuilder out = new StringBuilder("winds:");
        for (String s : List.of("own", MIX)) out.append(' ').append(WindPacks.changes(s));
        for (String p : WindPacks.PLACES)
            out.append(' ').append(GuideDef.chosenFor(p)).append('/').append(WindPacks.chosen(p));
        return out.toString();
    }
}
