package com.repit.guidingwind.client;

import com.repit.guidingwind.client.wind.IdPickerScreen;
import com.repit.guidingwind.client.wind.WindFolder;
import com.repit.guidingwind.guide.GuideScene;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Who shows the way: the wind, a creature, a model, or a guide of a pack; what it can do and how it behaves; with a window
 * where it walks through small scenes. Everything is the player's own config; "Save as a pack" writes it as a file.
 */
public class GuideScreen extends Screen {
    private static int scene;
    private final Screen parent;
    private Component message;
    /** The saved guide being changed: its file, its name, and what the sliders cannot show (animations, effects). */
    private static String editing = "", name = "";
    private static GuideDef rest;
    private boolean sure;

    public GuideScreen(Screen parent) {
        super(Component.translatable("screen.guidingwind.guide.title"));
        this.parent = parent;
    }

    private static String choice() {
        return ClientConfig.GUIDE.get().trim();
    }

    /** A guide of a pack brings its own settings. */
    private static boolean fromPack() {
        var id = net.minecraft.resources.ResourceLocation.tryParse(choice());
        var w = id == null ? null : com.repit.guidingwind.client.wind.WindPacks.all().get(id);
        return w != null && w.guide() != null;
    }

    @Override
    protected void init() {
        int x = 10, w = 120, x2 = x + w + 6, y = 28, row = 20;
        addRenderableWidget(Button.builder(Component.translatable("screen.guidingwind.guide", GuideDef.name(choice())), b -> minecraft.setScreen(IdPickerScreen.guides(this, id -> {
            ClientConfig.GUIDE.set(id);
            editing = "";
            ClientConfig.SPEC.save();
            rebuildWidgets();
        }))).bounds(x, y, w * 2 + 6, 18).build(com.repit.guidingwind.client.screen.Leather.Strip::new));
        y += row + 4;
        boolean mine = !choice().isEmpty() && !fromPack();
        if (mine) {
            int y2 = y;
            for (String m : GuideDef.MOVES) {
                addRenderableWidget(Button.builder(move(m), b -> {
                    List<String> l = new ArrayList<>(moves());
                    if (!l.remove(m)) l.add(m);
                    ClientConfig.GUIDE_MOVES.set(l.isEmpty() ? "walk" : String.join(",", l));
                    rebuildWidgets();
                }).bounds(x, y, w, 18).build(com.repit.guidingwind.client.screen.Leather.Strip::new));
                y += row;
            }
            addRenderableWidget(Button.builder(Component.translatable("screen.guidingwind.guide.auto"), b -> {
                ClientConfig.GUIDE_MOVES.set("");
                rebuildWidgets();
            }).bounds(x, y, w, 18).build(com.repit.guidingwind.client.screen.Leather.Strip::new));
            y += row;
            toggle(x, y, w, "ghost", ClientConfig.GUIDE_GHOST);
            y += row;
            toggle(x, y, w, "across", ClientConfig.GUIDE_ACROSS);
            slider(x2, y2, w, "nearest", ClientConfig.GUIDE_NEAREST, 1.5, 12);
            slider(x2, y2 + row, w, "farthest", ClientConfig.GUIDE_FARTHEST, 4, 32);
            slider(x2, y2 + row * 2, w, "faster", ClientConfig.GUIDE_FASTER, 1, 1.6);
            slider(x2, y2 + row * 3, w, "liveliness", ClientConfig.GUIDE_LIVELINESS, 0, 2);
            slider(x2, y2 + row * 4, w, "size", ClientConfig.GUIDE_SIZE, 0.3, 3);
            addRenderableWidget(Button.builder(Component.translatable(editing.isEmpty() ? "screen.guidingwind.guide.save" : "screen.guidingwind.guide.save_changes"), b -> {
                String file = !editing.isEmpty() ? editing : free(choice().replaceAll(".*[:/]", "").toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "_") + "_guide");
                GuideDef d = GuideDef.mine(choice());
                if (rest != null && !editing.isEmpty()) d = d.with(rest.animations(), rest.effects());
                boolean ok = WindFolder.saveGuide(file, name.isBlank() || editing.isEmpty() ? GuideDef.name(choice()).getString() : name, d);
                if (ok) { // chosen at once: its page has its name, and lets it be changed again
                    ClientConfig.GUIDE.set("guidingwind:" + file);
                    editing = "";
                }
                message = ok ? null : Component.translatable("screen.guidingwind.workshop.export_failed");
                rebuildWidgets();
            }).bounds(x2, y2 + row * 5, w, 18).build(com.repit.guidingwind.client.screen.Leather.Strip::new));
            addRenderableWidget(Button.builder(Component.translatable("screen.guidingwind.workshop.folder"), b -> net.minecraft.Util.getPlatform().openPath(WindFolder.ensure())).bounds(x2, y2 + row * 6, w, 18).build(com.repit.guidingwind.client.screen.Leather.Strip::new));
        }
        if (mine) {
            int y8 = 28 + row * 8 + 4;
            var held = GuideDef.mine(choice()).held();
            addRenderableWidget(Button.builder(Component.translatable("screen.guidingwind.guide.holds", held.isEmpty() ? Component.translatable("screen.guidingwind.guide.nothing") : held.getHoverName()), b -> minecraft.setScreen(IdPickerScreen.items(this, id -> {
                ClientConfig.GUIDE_HOLDS.set(id);
                rebuildWidgets();
            }))).bounds(x, y8, w, 18).build(com.repit.guidingwind.client.screen.Leather.Strip::new));
            addRenderableWidget(new com.repit.guidingwind.client.screen.Leather.Groove(x2, y8, w, 18, Component.empty(), (ClientConfig.GUIDE_LIGHT.get() + 1) / 16.0) {
                {
                    updateMessage();
                }

                private int level() {
                    return (int) Math.round(value * 16) - 1;
                }

                @Override
                protected void updateMessage() {
                    setMessage(Component.translatable("screen.guidingwind.guide.light", level() < 0 ? Component.translatable("screen.guidingwind.guide.light_auto") : level() == 0 ? Component.translatable("options.off") : Component.literal(String.valueOf(level()))));
                }

                @Override
                protected void applyValue() {
                    ClientConfig.GUIDE_LIGHT.set(level());
                }
            }).setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("screen.guidingwind.guide.light_hint")));
        }
        sure = false;
        if (fromPack() && WindFolder.ownGuide(choice())) {
            var box = new net.minecraft.client.gui.components.EditBox(font, x, 84, w * 2 + 6, 18, Component.translatable("screen.guidingwind.workshop.name"));
            box.setMaxLength(24);
            box.setValue(GuideDef.name(choice()).getString());
            box.setResponder(s -> {
                if (!s.isBlank()) WindFolder.saveGuide(file(), s.trim(), GuideDef.of(choice()) != null ? GuideDef.packed(choice()) : GuideDef.mine("minecraft:fox"));
            });
            addRenderableWidget(box);
            addRenderableWidget(Button.builder(Component.translatable("screen.guidingwind.guide.edit"), b -> {
                GuideDef d = GuideDef.packed(choice());
                editing = file();
                name = GuideDef.name(choice()).getString();
                rest = d;
                d.toConfig();
                rebuildWidgets();
            }).bounds(x, 106, w, 18).build(com.repit.guidingwind.client.screen.Leather.Strip::new));
            addRenderableWidget(Button.builder(Component.translatable("screen.guidingwind.guide.delete"), b -> {
                if (!sure) { // asked twice
                    sure = true;
                    b.setMessage(Component.translatable("screen.guidingwind.workshop.delete_sure"));
                    return;
                }
                String subject = GuideDef.packed(choice()).subject(), gone = choice();
                ClientConfig.GUIDE.set(subject);
                WindFolder.deleteGuide(gone);
                rebuildWidgets();
            }).bounds(x2, 106, w, 18).build(com.repit.guidingwind.client.screen.Leather.Strip::new));
        }
        int wx = 272, side = window();
        if (side > 70 && !choice().isEmpty()) {
            int by = 28 + side * 2 / 3 + 4;
            addRenderableWidget(Button.builder(Component.literal("<"), b -> scene = Math.floorMod(scene - 1, GuideScene.NAMES.size())).bounds(wx, by, 20, 18).build(com.repit.guidingwind.client.screen.Leather.Strip::new));
            addRenderableWidget(Button.builder(Component.literal(">"), b -> scene = (scene + 1) % GuideScene.NAMES.size()).bounds(wx + side - 20, by, 20, 18).build(com.repit.guidingwind.client.screen.Leather.Strip::new));
        }
        if (mine) addRenderableWidget(Button.builder(Component.translatable("screen.guidingwind.guide.reset"), b -> {
            for (var v : List.of(ClientConfig.GUIDE_NEAREST, ClientConfig.GUIDE_FARTHEST, ClientConfig.GUIDE_FASTER, ClientConfig.GUIDE_LIVELINESS, ClientConfig.GUIDE_SIZE)) v.set(v.getDefault());
            ClientConfig.GUIDE_LIGHT.set(ClientConfig.GUIDE_LIGHT.getDefault());
            ClientConfig.GUIDE_HOLDS.set("");
            ClientConfig.GUIDE_GHOST.set(ClientConfig.GUIDE_GHOST.getDefault());
            ClientConfig.GUIDE_ACROSS.set(ClientConfig.GUIDE_ACROSS.getDefault());
            ClientConfig.GUIDE_MOVES.set(ClientConfig.GUIDE_MOVES.getDefault()); // the creature decides again
            message = Component.translatable("screen.guidingwind.guide.reset_done");
            rebuildWidgets();
        }).bounds(x, 28 + row * 9 + 6, w, 18).build(com.repit.guidingwind.client.screen.Leather.Strip::new));
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose()).bounds(mine ? x2 : x, 28 + row * 9 + 6, mine ? w : w * 2 + 6, 18).build(com.repit.guidingwind.client.screen.Leather.Strip::new));
    }

    private static String file() {
        return choice().substring(choice().indexOf(':') + 1);
    }

    /** A file name not taken yet. */
    private static String free(String file) {
        String f = file;
        for (int n = 2; WindFolder.ownGuide("guidingwind:" + f); n++) f = file + "_" + n;
        return f;
    }

    private int window() {
        return Math.min(220, width - 278);
    }

    private static List<String> moves() {
        List<String> l = new ArrayList<>();
        for (String m : ClientConfig.GUIDE_MOVES.get().split(",")) if (GuideDef.MOVES.contains(m.trim())) l.add(m.trim());
        return l;
    }

    private static Component onOff(Component name, boolean on) {
        return Component.literal("").append(name).append(": ").append(Component.translatable(on ? "options.on" : "options.off"));
    }

    /** With nothing chosen, the creature decides: shown as such. */
    private static Component move(String m) {
        Component name = Component.translatable("screen.guidingwind.guide.move." + m);
        return ClientConfig.GUIDE_MOVES.get().isBlank() ? Component.literal("").append(name).append(": ").append(Component.translatable("screen.guidingwind.guide.auto_short")) : onOff(name, moves().contains(m));
    }

    private void toggle(int x, int y, int w, String key, ModConfigSpec.BooleanValue v) {
        Supplier<Component> text = () -> onOff(Component.translatable("screen.guidingwind.guide." + key), v.get());
        addRenderableWidget(Button.builder(text.get(), b -> {
            v.set(!v.get());
            b.setMessage(text.get());
        }).bounds(x, y, w, 18).build(com.repit.guidingwind.client.screen.Leather.Strip::new));
    }

    private void slider(int x, int y, int w, String key, ModConfigSpec.DoubleValue v, double min, double max) {
        addRenderableWidget(new com.repit.guidingwind.client.screen.Leather.Groove(x, y, w, 18, Component.empty(), net.minecraft.util.Mth.clamp((v.get() - min) / (max - min), 0, 1)) {
            {
                updateMessage();
            }

            @Override
            protected void updateMessage() {
                setMessage(Component.translatable("screen.guidingwind.guide." + key, String.format(Locale.ROOT, max - min > 5 ? "%.1f" : "%.2f", min + value * (max - min))));
            }

            @Override
            protected void applyValue() {
                v.set(Math.round((min + value * (max - min)) * 100) / 100.0);
            }
        });
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        com.repit.guidingwind.client.screen.Leather.panel(g, 0, 0, 266, 28 + 20 * 10 + 10);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        g.drawString(font, title, 10, 12, 0xFFE8DCC0, false);
        Component note = choice().isEmpty() ? Component.translatable("screen.guidingwind.guide.wind") : fromPack() ? Component.translatable(WindFolder.ownGuide(choice()) ? "screen.guidingwind.guide.own_pack" : "screen.guidingwind.guide.pack") : null;
        if (note != null) g.drawWordWrap(font, note, 10, 56, 246, 0xFFE8DCC0);
        int wx = 272, side = window();
        GuideDef d = GuideDef.of(choice());
        if (side <= 70 || choice().isEmpty()) return;
        String name = GuideScene.NAMES.get(scene);
        Component why = d == null ? Component.translatable("screen.guidingwind.guide.none") : GuidePreview.draw(g, wx, 28, wx + side, 28 + side * 2 / 3, name, d);
        int by = 28 + side * 2 / 3 + 4;
        g.drawCenteredString(font, Component.translatable("screen.guidingwind.guide.scene." + name), wx + side / 2, by + 5, 0xFFFFFFFF);
        if (message != null) why = message;
        if (why != null) g.drawWordWrap(font, why, wx, by + 24, side, 0xFFFFB080);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void removed() {
        GuidePreview.clear();
        ClientConfig.SPEC.save();
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }
}
