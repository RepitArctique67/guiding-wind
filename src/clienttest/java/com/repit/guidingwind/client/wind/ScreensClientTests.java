package com.repit.guidingwind.client.wind;

import static io.github.peterbax117.modtestharness.client.ClientTestContext.check;

import com.electronwill.nightconfig.core.UnmodifiableConfig;
import com.electronwill.nightconfig.core.file.FileWatcher;
import com.repit.guidingwind.client.ClientConfig;
import com.repit.guidingwind.client.GuideAccess;
import com.repit.guidingwind.client.GuideDef;
import com.repit.guidingwind.client.GuideScreen;
import com.repit.guidingwind.compat.livingwind.LivingWindProfile;
import com.repit.guidingwind.compat.livingwind.LivingWindScreen;
import io.github.peterbax117.modtestharness.client.*;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * The settings screens: every button is on the page, on top of no other, and can be clicked. What each screen shows and
 * what each click changes is written to build/clienttest/screens.txt: compare the file before and after a change that
 * should change nothing.
 */
@ClientTestHolder
public final class ScreensClientTests {
    private static final String MIX = "custom", SAVED = "guidingwind:test_guide", POSTER = "test";
    /** These open a window of the computer. */
    private static final Set<String> OUTSIDE =
            Set.of("screen.guidingwind.workshop.folder", "screen.guidingwind.workshop.export");

    /** A screen in a known state: {@code before} prepares the settings, {@code open} makes the screen. */
    private record Case(String name, Runnable before, Supplier<Screen> open) {}

    private static List<Case> cases() {
        List<Case> out = new ArrayList<>();
        out.add(new Case("workshop, a wind of the mod", () -> {}, () -> new WindWorkshopScreen(null, "own")));
        out.add(new Case(
                "workshop, advanced",
                () -> WindWorkshopScreen.advanced = true,
                () -> new WindWorkshopScreen(null, "own")));
        out.add(new Case("workshop, a mix", ScreensClientTests::mix, () -> new WindWorkshopScreen(null, MIX)));
        out.add(new Case(
                "workshop, a mix without settings",
                () -> mix("minecraft:flame"),
                () -> new WindWorkshopScreen(null, MIX)));
        out.add(new Case("particle settings", ScreensClientTests::mix, () -> new ParticleSettingsScreen(null, MIX)));
        out.add(new Case(
                "particle settings, one particle",
                () -> mix("minecraft:block{block_state:{Name:\"minecraft:stone\"}}"),
                () -> new ParticleSettingsScreen(null, MIX)));
        out.add(guide("no creature", ""));
        out.add(guide("a creature", "minecraft:fox"));
        out.add(guide("a saved guide", SAVED));
        out.add(new Case(
                "guide, in caves",
                () -> GuideDef.chooseFor("cave", "minecraft:wolf"),
                () -> new GuideScreen(null, "cave")));
        out.add(new Case("guide, a poster", () -> {}, () -> new GuideScreen(null, null, GuideAccess.POSTER + POSTER)));
        for (var preset : LivingWindProfile.Preset.values())
            out.add(new Case(
                    "living wind, " + preset,
                    () -> ClientConfig.LW_PRESET.set(preset),
                    () -> new LivingWindScreen(null)));
        return out;
    }

    private static Case guide(String name, String id) {
        return new Case("guide, " + name, () -> ClientConfig.GUIDE.set(id), () -> new GuideScreen(null));
    }

    private static void mix() {
        mix(
                "minecraft:dust{color:[1.0f,0.5f,0.25f],scale:1.0f}",
                "minecraft:dust_color_transition{from_color:[1.0f,0.0f,0.0f],scale:1.0f,to_color:[0.0f,0.0f,1.0f]}",
                "minecraft:flame");
    }

    private static void mix(String... particles) {
        WindPacks.tweak(WindDef.neutral(MIX).withName("Test mix").withParticles(List.of(particles)));
    }

    @ClientTest(value = "every button of the settings screens is in its place and works", order = 23)
    public static void buttons(ClientTestContext ctx) throws IOException {
        // the screens save the settings: the game must not read the file again in the middle of the test
        FileWatcher.defaultInstance().removeWatch(FMLPaths.CONFIGDIR.get().resolve("guidingwind-client.toml"));
        StringBuilder out = new StringBuilder();
        ctx.onClient(() -> {
            Map<ModConfigSpec.ConfigValue<?>, Object> kept = values();
            Map<String, String> places = new HashMap<>();
            for (String p : WindPacks.PLACES) places.put(p, GuideDef.chosenFor(p));
            try {
                for (Case c : cases()) {
                    Screen screen = open(c, kept, places);
                    out.append("== ").append(c.name).append('\n').append(shown(screen));
                    apart(c.name, screen);
                    int count = widgets(screen).size();
                    for (int i = 0; i < count; i++) click(open(c, kept, places), i, out);
                }
            } finally {
                close(kept, places);
                GuideAccess.set(List.of(), List.of("minecraft:fox"), List.of(), true);
            }
        });
        Path file =
                Path.of(System.getProperty("modtestharness.clienttest.report")).resolveSibling("screens.txt");
        Files.createDirectories(file.getParent());
        Files.writeString(file, out);
    }

    private static Screen open(Case c, Map<ModConfigSpec.ConfigValue<?>, Object> kept, Map<String, String> places) {
        close(kept, places);
        ClientConfig.GUIDE_MOVES.set("walk,fly");
        check(WindFolder.saveGuide("test_guide", "Test guide", GuideDef.mine("minecraft:fox")), "no guide saved");
        CompoundTag poster = new CompoundTag();
        poster.putString("key", POSTER);
        poster.putString("id", "minecraft:fox");
        poster.putString("name", "Test poster");
        poster.putString("places", "outdoor,cave");
        GuideAccess.set(List.of(poster), List.of("minecraft:fox"), List.of(), true);
        c.before.run();
        Screen screen = c.open.get();
        Minecraft.getInstance().setScreen(screen);
        return screen;
    }

    /** Everything as before the test. */
    private static void close(Map<ModConfigSpec.ConfigValue<?>, Object> kept, Map<String, String> places) {
        Minecraft.getInstance().setScreen(null);
        kept.forEach(ScreensClientTests::put);
        places.forEach(GuideDef::chooseFor);
        for (String s : WindPacks.customs()) WindPacks.forget(s);
        WindPacks.reset("own");
        WindTest.debug = false;
        WindWorkshopScreen.advanced = false;
        for (String id : List.of(SAVED, "guidingwind:fox_guide", "guidingwind:wolf_guide"))
            if (WindFolder.ownGuide(id)) WindFolder.deleteGuide(id);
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

    private static List<AbstractWidget> widgets(Screen screen) {
        return screen.children().stream()
                .filter(AbstractWidget.class::isInstance)
                .map(AbstractWidget.class::cast)
                .toList();
    }

    private static String shown(Screen screen) {
        StringBuilder out = new StringBuilder();
        var mc = Minecraft.getInstance();
        for (var w : widgets(screen)) {
            out.append("  %d,%d %dx%d %s".formatted(w.getX(), w.getY(), w.getWidth(), w.getHeight(), text(w)));
            if (!w.active) out.append(" (off)");
            if (w.getTooltip() != null) {
                out.append(" | ");
                for (var line : w.getTooltip().toCharSequence(mc))
                    line.accept((at, style, point) -> {
                        out.appendCodePoint(point);
                        return true;
                    });
            }
            out.append('\n');
        }
        return out.toString();
    }

    private static String text(AbstractWidget w) {
        return w instanceof EditBox box
                ? "[" + box.getValue() + "]"
                : w.getMessage().getString();
    }

    /** No button on top of another, none outside of the window. */
    private static void apart(String name, Screen screen) {
        var all = widgets(screen);
        for (int i = 0; i < all.size(); i++) {
            var a = all.get(i);
            check(
                    a.getX() >= 0 && a.getY() >= 0 && a.getRight() <= screen.width && a.getBottom() <= screen.height,
                    name + ": outside of the window: " + text(a));
            for (var b : all.subList(i + 1, all.size()))
                check(
                        a.getRight() <= b.getX()
                                || b.getRight() <= a.getX()
                                || a.getBottom() <= b.getY()
                                || b.getBottom() <= a.getY(),
                        name + ": " + text(a) + " and " + text(b) + " are on top of each other");
        }
    }

    /** Clicks one button at three quarters of its width, types in it if it is a text box, and writes what changed. */
    private static void click(Screen screen, int index, StringBuilder out) {
        var mc = Minecraft.getInstance();
        check(index < widgets(screen).size(), "the page does not open twice the same way: " + shown(screen));
        var w = widgets(screen).get(index);
        if (OUTSIDE.contains(key(w.getMessage()))) return;
        var before = values();
        String was = shown(screen), mixes = mixes();
        out.append("-- click ").append(text(w)).append('\n');
        press(screen, w);
        if (w instanceof EditBox && mc.screen == screen) screen.charTyped('1', 0);
        var after = values();
        after.forEach((setting, v) -> {
            if (!Objects.equals(v, before.get(setting)))
                out.append("  ")
                        .append(String.join(".", setting.getPath()))
                        .append(" = ")
                        .append(v)
                        .append('\n');
        });
        if (!mixes().equals(mixes)) out.append("  ").append(mixes()).append('\n');
        if (mc.screen != screen)
            out.append("  opens ")
                    .append(mc.screen == null ? "nothing" : mc.screen.getClass().getSimpleName())
                    .append('\n');
        else if (!shown(screen).equals(was)) out.append(shown(screen).indent(2));
    }

    private static void press(Screen screen, AbstractWidget w) {
        double x = w.getX() + w.getWidth() * 0.75, y = w.getY() + w.getHeight() / 2.0;
        screen.mouseClicked(x, y, 0);
        if (Minecraft.getInstance().screen == screen) screen.mouseReleased(x, y, 0);
    }

    private static String mixes() {
        StringBuilder out = new StringBuilder("winds:");
        for (String s : List.of("own", MIX)) out.append(' ').append(WindPacks.changes(s));
        for (String p : WindPacks.PLACES) out.append(' ').append(GuideDef.chosenFor(p));
        return out.toString();
    }

    private static String key(Component text) {
        return text.getContents() instanceof TranslatableContents t ? t.getKey() : "";
    }

    private ScreensClientTests() {}
}
