package com.repit.guidingwind.client.wind;

import com.repit.guidingwind.client.Palette;
import com.repit.guidingwind.client.screen.Leather;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * The wind workshop: pick a wind, tune it with sliders (applied at once to every new particle), test it in the world
 * toward a point 30 blocks ahead, undo or reset. It says in which places this wind blows. Saved by itself.
 */
public class WindWorkshopScreen extends Screen {
    private final Screen parent;

    /** Where the workshop goes back to. */
    Screen back() {
        return parent;
    }
    /** One wind and one ablaze wind, whatever their sprites ({@link WindSkin}). */
    private final List<String> styles = new ArrayList<>(
            List.of("own", "own_fire", "firefly", "bubble", "dust_ball", "mist", "tumbleweed", "ally", "footprint"));

    private int index;
    private WindDef d;
    private Component message;
    /** Its settings when this page opened on it, to undo. */
    private WindDef before;

    private static boolean advanced;
    private boolean sure;

    /** Adjusts this wind (the player may step to the others). */
    public WindWorkshopScreen(Screen parent, String style) {
        super(Component.translatable("screen.guidingwind.workshop"));
        this.parent = parent;
        styles.removeIf(WindPacks::former);
        styles.addAll(WindPacks.customs());
        index = Math.max(0, styles.indexOf(WindSkin.base(style)));
        before = WindPacks.changes(style());
    }

    String style() {
        return styles.get(index);
    }

    @Override
    protected void init() {
        build();
        Leather.autoTips(children()); // an explanation on every setting
    }

    private void build() {
        d = WindPacks.raw(style());
        int x = 10, w = 120, x2 = x + w + 6, y0 = 28, y = y0 + 24, row = 20;
        addRenderableWidget(Button.builder(Component.literal("<"), b -> pick(-1))
                .bounds(x, y0, 20, 18)
                .build(Leather.Strip::new));
        addRenderableWidget(Button.builder(Component.literal(">"), b -> pick(1))
                .bounds(x2 + w - 20, y0, 20, 18)
                .build(Leather.Strip::new));
        if (WindPacks.custom(style())) { // its maker names it
            var name = new EditBox(
                    font, x + 24, y0, w * 2 + 6 - 48, 18, Component.translatable("screen.guidingwind.workshop.name"));
            name.setMaxLength(24);
            name.setHint(Component.translatable("screen.guidingwind.workshop.name"));
            name.setValue(WindPacks.name(style()).getString());
            name.setResponder(s -> {
                d = d.withName(s.isBlank() ? style() : s.trim());
                WindPacks.tweak(d);
            });
            addRenderableWidget(name);
        }
        // Left column: how it moves and glows. Right column: its colour, then the actions.
        slider(
                x,
                y,
                w,
                "length",
                0.2,
                3,
                () -> d.length(),
                v -> set(v, d.lifetime(), d.density(), d.speed(), d.opacity(), d.tint(), d.light()));
        y += row;
        slider(
                x,
                y,
                w,
                "lifetime",
                0.2,
                3,
                () -> d.lifetime(),
                v -> set(d.length(), v, d.density(), d.speed(), d.opacity(), d.tint(), d.light()));
        y += row;
        slider(
                x,
                y,
                w,
                "density",
                0,
                4,
                () -> d.density(),
                v -> set(d.length(), d.lifetime(), v, d.speed(), d.opacity(), d.tint(), d.light()));
        y += row;
        boolean mix = WindPacks.custom(style()); // any particle moves forward as told, even those made to stay in place
        slider(
                x,
                y,
                w,
                mix ? "forward" : "speed",
                mix ? 0 : 0.2,
                3,
                () -> d.speed(),
                v -> set(d.length(), d.lifetime(), d.density(), v, d.opacity(), d.tint(), d.light()));
        y += row;
        slider(
                x,
                y,
                w,
                "opacity",
                0.1,
                1.5,
                () -> d.opacity(),
                v -> set(d.length(), d.lifetime(), d.density(), d.speed(), v, d.tint(), d.light()));
        y += row;
        slider(
                x,
                y,
                w,
                "light",
                0,
                15,
                () -> d.light(),
                v -> set(d.length(), d.lifetime(), d.density(), d.speed(), d.opacity(), d.tint(), (int) Math.round(v)));
        y += row;
        boolean settings = mix && ParticleSettingsScreen.useful(style()); // only for a mix whose particles have some
        if (mix)
            addRenderableWidget(Button.builder(
                            Component.translatable("screen.guidingwind.workshop.particles"),
                            b -> minecraft.setScreen(new ParticleBrowserScreen(this)))
                    .bounds(x, y, settings ? w / 2 - 2 : w, 18)
                    .build(Leather.Strip::new));
        if (settings)
            addRenderableWidget(Button.builder(
                            Component.translatable("screen.guidingwind.workshop.settings"),
                            b -> minecraft.setScreen(new ParticleSettingsScreen(this, style())))
                    .bounds(x + w / 2 + 2, y, w / 2 - 2, 18)
                    .build(Leather.Strip::new));
        y = y0 + 24;
        for (int column = 0; column < 3; column++) {
            int shift = 16 - 8 * column;
            slider(
                    x2,
                    y,
                    w,
                    column == 0 ? "red" : column == 1 ? "green" : "blue",
                    0,
                    255,
                    () -> d.tint() >> shift & 255,
                    v -> set(
                            d.length(),
                            d.lifetime(),
                            d.density(),
                            d.speed(),
                            d.opacity(),
                            d.tint() & ~(255 << shift) | ((int) Math.round(v) & 255) << shift,
                            d.light()));
            y += row;
        }
        addRenderableWidget(Button.builder(Component.translatable("screen.guidingwind.workshop.test"), b -> {
                    if (!WindTest.start(style()))
                        b.setMessage(Component.translatable("screen.guidingwind.workshop.test_unavailable"));
                })
                .bounds(x2, y, w, 18)
                .build(Leather.Strip::new));
        y += row;
        addRenderableWidget(Button.builder(Component.translatable("screen.guidingwind.workshop.undo"), b -> {
                    WindPacks.restore(style(), before);
                    message = Component.translatable("screen.guidingwind.workshop.undone");
                    rebuildWidgets();
                })
                .bounds(x2, y, w, 18)
                .build(Leather.Strip::new));
        y += row;
        addRenderableWidget(Button.builder(Component.translatable("screen.guidingwind.workshop.reset"), b -> {
                    WindPacks.reset(style()); // its settings and its mix; where it is used stays
                    message = Component.translatable(
                            "screen.guidingwind.workshop.reset_done", WindPacks.name(WindSkin.draw(style())));
                    rebuildWidgets();
                })
                .bounds(x2, y, w, 18)
                .build(Leather.Strip::new));
        y += row;
        addRenderableWidget(Button.builder(Component.translatable("screen.guidingwind.workshop.advanced"), b -> {
                    advanced = !advanced;
                    rebuildWidgets();
                })
                .bounds(x2, y, w, 18)
                .build(Leather.Strip::new));
        y += row + 2;
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
                .bounds(WindPacks.mine(style()) ? x2 : x, y, WindPacks.mine(style()) ? w : w * 2 + 6, 18)
                .build(Leather.Strip::new));
        if (WindPacks.mine(style()))
            addRenderableWidget(Button.builder(Component.translatable("screen.guidingwind.workshop.delete"), b -> {
                        if (!sure) { // asked twice
                            sure = true;
                            b.setMessage(Component.translatable("screen.guidingwind.workshop.delete_sure"));
                            return;
                        }
                        WindPacks.delete(style());
                        onClose();
                    })
                    .bounds(x, y, w, 18)
                    .build(Leather.Strip::new));
        sure = false;
        if (!advanced) return;
        int ax = 272, aw = Math.min(150, width - ax - 6);
        if (aw < 60) return;
        y = 190;
        addRenderableWidget(Button.builder(
                        Component.translatable(
                                WindTest.debug
                                        ? "screen.guidingwind.workshop.debug_on"
                                        : "screen.guidingwind.workshop.debug_off"),
                        b -> {
                            WindTest.debug = !WindTest.debug;
                            rebuildWidgets();
                        })
                .bounds(ax, y, aw, 18)
                .build(Leather.Strip::new));
        addRenderableWidget(
                Button.builder(Component.translatable("screen.guidingwind.workshop.folder"), b -> Util.getPlatform()
                                .openPath(WindFolder.ensure()))
                        .bounds(ax, y + 20, aw / 2 - 2, 18)
                        .build(Leather.Strip::new));
        addRenderableWidget(Button.builder(Component.translatable("screen.guidingwind.workshop.export"), b -> {
                    WindPacks.save();
                    var out = WindFolder.export();
                    message = out != null
                            ? Component.translatable(
                                    "screen.guidingwind.workshop.exported",
                                    out.getFileName().toString())
                            : Component.translatable("screen.guidingwind.workshop.export_failed");
                    if (out != null) Util.getPlatform().openPath(out.getParent());
                })
                .bounds(ax + aw / 2 + 2, y + 20, aw / 2 - 2, 18)
                .build(Leather.Strip::new));
    }

    private void pick(int step) {
        index = Math.floorMod(index + step, styles.size());
        before = WindPacks.changes(style());
        message = null;
        rebuildWidgets();
    }

    private void set(
            double length, double lifetime, double density, double speed, double opacity, int tint, int light) {
        d = d.with(length, lifetime, density, speed, opacity, tint, light);
        WindPacks.tweak(d); // live: every new particle of this style reads it
    }

    private void slider(
            int x, int y, int w, String key, double min, double max, DoubleSupplier get, DoubleConsumer put) {
        addRenderableWidget(
                new Leather.Groove(x, y, w, 18, Component.empty(), (get.getAsDouble() - min) / (max - min)) {
                    {
                        updateMessage();
                    }

                    @Override
                    protected void updateMessage() {
                        double v = min + value * (max - min);
                        setMessage(Component.translatable(
                                "screen.guidingwind.workshop." + key,
                                max > 20 || key.equals("light")
                                        ? String.valueOf((int) Math.round(v))
                                        : String.format("%.2f", v)));
                    }

                    @Override
                    protected void applyValue() {
                        put.accept(min + value * (max - min));
                    }
                });
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        Leather.panel(g, 0, 0, 266, 242); // a panel at the left; the world stays visible for the test
    }

    /** "Used in: caves, under water": what these settings will change. */
    private Component usedIn() {
        var places = WindPacks.placesOf(style());
        if (style().equals("footprint")) return Component.translatable("screen.guidingwind.workshop.used_tracks");
        if (places.isEmpty()) return Component.translatable("screen.guidingwind.workshop.used_nowhere");
        var list = Component.literal("");
        for (int i = 0; i < places.size(); i++)
            list.append(i == 0 ? "" : ", ").append(MyWindsScreen.place(places.get(i)));
        return Component.translatable("screen.guidingwind.workshop.used_in", list);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawString(font, title, 10, 12, Palette.TEXT, false);
        if (!WindPacks.custom(style()))
            graphics.drawCenteredString(font, WindPacks.name(WindSkin.draw(style())), 10 + 123, 33, Palette.WHITE);
        graphics.drawWordWrap(
                font,
                message != null ? message : usedIn(),
                10,
                216,
                246,
                message != null ? Palette.TEXT : Palette.CHOSEN);
        // the 3D window beside the panel
        int wx = 272, side = Math.min(150, Math.min(width - wx - 6, 52 + 6 * 20 - 28));
        if (side > 70) WindPreview3D.draw(graphics, wx, 28, wx + side, 28 + side, style(), d);
    }

    /** Files dropped on the window: imported into the wind folder (it reloads by itself). */
    @Override
    public void onFilesDrop(List<Path> files) {
        int n = WindFolder.importFiles(files);
        // at once: the folder's watch may take a while, and misses a new sub-folder
        if (n > 0) minecraft.reloadResourcePacks();
        message = Component.translatable("screen.guidingwind.workshop.imported", n);
    }

    @Override
    public boolean isPauseScreen() {
        return false; // the test wind blows while the workshop is open
    }

    @Override
    public void removed() {
        WindPacks.save(); // nothing to remember to do
        PreviewParticles.clear();
    }

    @Override
    public void onClose() {
        for (String s : WindPacks.customs())
            if (WindPacks.mine(s) && WindPacks.raw(s).particles().isEmpty())
                WindPacks.delete(s); // nothing was put in it
        minecraft.setScreen(parent);
    }
}
