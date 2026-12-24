package com.repit.guidingwind.client.wind;

import static com.repit.guidingwind.client.wind.TestSettings.*;
import static io.github.peterbax117.modtestharness.client.ClientTestContext.check;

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
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

/**
 * The settings screens: every button is on the page, on top of no other, and can be clicked. What each screen shows and
 * what each click changes is written to build/clienttest/screens.txt: compare the file before and after a change that
 * should change nothing.
 */
@ClientTestHolder
public final class ScreensClientTests {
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
        out.add(new Case(
                "workshop, a mix", ScreensClientTests::threeParticles, () -> new WindWorkshopScreen(null, MIX)));
        out.add(new Case(
                "workshop, a mix without settings",
                () -> mix("minecraft:flame"),
                () -> new WindWorkshopScreen(null, MIX)));
        out.add(new Case(
                "particle settings", ScreensClientTests::threeParticles, () -> new ParticleSettingsScreen(null, MIX)));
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

    private static void threeParticles() {
        mix(
                "minecraft:dust{color:[1.0f,0.5f,0.25f],scale:1.0f}",
                "minecraft:dust_color_transition{from_color:[1.0f,0.0f,0.0f],scale:1.0f,to_color:[0.0f,0.0f,1.0f]}",
                "minecraft:flame");
    }

    @ClientTest(value = "every button of the settings screens is in its place and works", order = 23)
    public static void buttons(ClientTestContext ctx) throws IOException {
        StringBuilder out = new StringBuilder();
        ctx.onClient(() -> {
            try (TestSettings settings = new TestSettings()) {
                for (Case c : cases()) {
                    Screen screen = open(c, settings);
                    out.append("== ").append(c.name).append('\n').append(shown(screen));
                    apart(c.name, screen);
                    int count = widgets(screen).size();
                    for (int i = 0; i < count; i++) click(open(c, settings), i, out);
                }
            }
        });
        Path file =
                Path.of(System.getProperty("modtestharness.clienttest.report")).resolveSibling("screens.txt");
        Files.createDirectories(file.getParent());
        Files.writeString(file, out);
    }

    private static Screen open(Case c, TestSettings settings) {
        settings.known();
        c.before.run();
        Screen screen = c.open.get();
        Minecraft.getInstance().setScreen(screen);
        return screen;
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
        var before = state();
        String was = shown(screen);
        out.append("-- click ").append(text(w)).append('\n');
        press(screen, w);
        if (w instanceof EditBox && mc.screen == screen) screen.charTyped('1', 0);
        out.append(changes(before));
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

    private static String key(Component text) {
        return text.getContents() instanceof TranslatableContents t ? t.getKey() : "";
    }

    private ScreensClientTests() {}
}
