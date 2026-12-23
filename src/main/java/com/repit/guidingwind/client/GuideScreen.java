package com.repit.guidingwind.client;

import com.repit.guidingwind.client.screen.Leather;
import com.repit.guidingwind.client.wind.IdPickerScreen;
import com.repit.guidingwind.client.wind.MyWindsScreen;
import com.repit.guidingwind.client.wind.WindFolder;
import com.repit.guidingwind.client.wind.WindPacks;
import com.repit.guidingwind.compat.geckolib.GeckoWinds;
import com.repit.guidingwind.guide.GuideScene;
import com.repit.guidingwind.network.GuideEditPayload;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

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

    /** The kind of place whose creature is shown; null: the one for everywhere. */
    private final @Nullable String place;

    public GuideScreen(Screen parent) {
        this(parent, null);
    }

    public GuideScreen(Screen parent, @Nullable String place) {
        this(parent, place, null);
    }

    /** {@code fixed}: the guide of the book's board being set (a poster, or a creature), not the one chosen. */
    public GuideScreen(Screen parent, @Nullable String place, @Nullable String fixed) {
        super(
                fixed != null
                        ? Component.translatable("screen.guidingwind.guide.title_of", GuideDef.name(fixed))
                        : place == null
                                ? Component.translatable("screen.guidingwind.guide.title")
                                : Component.translatable(
                                        "screen.guidingwind.guide.title_in", MyWindsScreen.place(place)));
        this.parent = parent;
        this.place = place;
        this.fixed = fixed;
    }

    private final @Nullable String fixed;

    private String choice() {
        return fixed != null ? fixed : place == null ? ClientConfig.GUIDE.get().trim() : GuideDef.chosenFor(place);
    }

    private void pick(String id) {
        if (fixed != null) { // a poster takes another creature (creative); the board's others stay as they are
            if (poster() && !id.isEmpty() && !id.startsWith(GuideAccess.POSTER)) {
                var data = new CompoundTag();
                data.putString("id", id);
                PacketDistributor.sendToServer(
                        new GuideEditPayload("edit", fixed.substring(GuideAccess.POSTER.length()), data));
            }
            return;
        }
        if (place == null) ClientConfig.GUIDE.set(id);
        else GuideDef.chooseFor(place, id);
    }

    /** A poster of the book: its settings are on the page, kept by the server. */
    private boolean poster() {
        return GuideAccess.poster(choice()) != null;
    }

    /** A guide the player saved: its settings are on the page, kept in its file. */
    private boolean own() {
        return fromPack() && WindFolder.ownGuide(choice());
    }

    /** The player's settings for plain creatures, put aside while a saved guide's are on the page. */
    private static GuideDef aside;

    /** A saved guide is chosen: its settings come on the page; another choice: the player's own come back. */
    private void follow() {
        if (own() || poster()) {
            if (editing.equals(file())) return;
            keep();
            if (aside == null) aside = GuideDef.mine("");
            GuideDef guide = poster() ? GuideDef.of(choice()) : GuideDef.packed(choice());
            if (guide == null) return;
            editing = file();
            name = GuideDef.name(choice()).getString();
            rest = guide;
            guide.toConfig();
        } else {
            keep();
            editing = "";
            if (aside != null) aside.toConfig();
            aside = null;
        }
    }

    /** The saved guide on the page is written back to its file, as it is now. */
    private void keep() {
        if (editing.isEmpty() || rest == null || aside == null) return;
        if (editing.startsWith("poster/")) { // the server keeps it
            var data = new CompoundTag();
            data.putString("guide", live().toJson().toString());
            PacketDistributor.sendToServer(new GuideEditPayload("edit", editing.substring("poster/".length()), data));
            return;
        }
        WindFolder.saveGuide(editing, name.isBlank() ? rest.subject() : name, live());
    }

    /** What the page shows now, for the saved guide being changed. */
    private GuideDef live() {
        GuideDef guide = GuideDef.mine(rest.subject()).with(rest.animations(), rest.effects());
        return editing.startsWith("poster/")
                ? new GuideDef(
                        guide.subject(),
                        guide.moves(),
                        guide.nearest(),
                        guide.farthest(),
                        guide.faster(),
                        guide.liveliness(),
                        guide.size(),
                        guide.ghost(),
                        guide.across(),
                        guide.light(),
                        rest.holds(),
                        guide.animations(),
                        guide.effects())
                : guide; // a poster's held item is given in the book
    }

    /** A guide of a pack brings its own settings. */
    private boolean fromPack() {
        var id = ResourceLocation.tryParse(choice());
        var w = id == null ? null : WindPacks.all().get(id);
        return w != null && w.guide() != null;
    }

    @Override
    protected void init() {
        build();
        Leather.autoTips(children()); // an explanation on every setting
    }

    private void build() {
        int x = 10, w = 120, x2 = x + w + 6, y = 28, row = 20;
        follow();
        var who = addRenderableWidget(Button.builder(
                        Component.translatable("screen.guidingwind.guide", GuideDef.name(choice())),
                        b -> minecraft.setScreen(IdPickerScreen.guides(this, id -> {
                            keep();
                            pick(id);
                            ClientConfig.SPEC.save();
                            rebuildWidgets();
                        })))
                .bounds(x, y, w * 2 + 6, 18)
                .build(Leather.Strip::new));
        // a poster's creature changes in creative only
        who.active = fixed == null || poster() && GuideAccess.creative();
        y += row + 4;
        boolean mine = !choice().isEmpty() && (!fromPack() || own()), saved = own(), board = poster();
        if (mine) {
            int y2 = y;
            for (String move : GuideDef.MOVES) {
                addRenderableWidget(Button.builder(move(move), b -> {
                            List<String> l = new ArrayList<>(moves());
                            if (!l.remove(move)) l.add(move);
                            ClientConfig.GUIDE_MOVES.set(l.isEmpty() ? "walk" : String.join(",", l));
                            rebuildWidgets();
                        })
                        .bounds(x, y, w, 18)
                        .build(Leather.Strip::new));
                y += row;
            }
            addRenderableWidget(Button.builder(Component.translatable("screen.guidingwind.guide.auto"), b -> {
                        ClientConfig.GUIDE_MOVES.set("");
                        rebuildWidgets();
                    })
                    .bounds(x, y, w, 18)
                    .build(Leather.Strip::new));
            y += row;
            toggle(x, y, w / 2 - 1, "ghost", ClientConfig.GUIDE_GHOST);
            toggle(x + w / 2 + 1, y, w / 2 - 1, "across", ClientConfig.GUIDE_ACROSS);
            y += row;
            toggle(x, y, w, "windtoo", ClientConfig.GUIDE_WIND);
            slider(x2, y2, w, "nearest", ClientConfig.GUIDE_NEAREST, 1.5, 12);
            slider(x2, y2 + row, w, "farthest", ClientConfig.GUIDE_FARTHEST, 4, 32);
            slider(x2, y2 + row * 2, w, "faster", ClientConfig.GUIDE_FASTER, 1, 1.6);
            slider(x2, y2 + row * 3, w, "liveliness", ClientConfig.GUIDE_LIVELINESS, 0, 2);
            slider(x2, y2 + row * 4, w, "size", ClientConfig.GUIDE_SIZE, 0.3, 3);
            if (saved) { // its name, and a way to throw it away; every change is kept by itself
                var box = new EditBox(
                        font, x2, y2 + row * 5, w, 18, Component.translatable("screen.guidingwind.workshop.name"));
                box.setMaxLength(24);
                box.setValue(name);
                box.setResponder(s -> name = s.trim());
                addRenderableWidget(box);
                addRenderableWidget(Button.builder(Component.translatable("screen.guidingwind.guide.delete"), b -> {
                            if (!sure) { // asked twice
                                sure = true;
                                b.setMessage(Component.translatable("screen.guidingwind.workshop.delete_sure"));
                                return;
                            }
                            String subject = rest.subject(), gone = choice();
                            editing = "";
                            pick(subject);
                            WindFolder.deleteGuide(gone);
                            rebuildWidgets();
                        })
                        .bounds(x2, y2 + row * 6, w, 18)
                        .build(Leather.Strip::new));
            } else if (!board)
                addRenderableWidget(Button.builder(Component.translatable("screen.guidingwind.guide.save"), b -> {
                            String file = free(choice().replaceAll(".*[:/]", "")
                                            .toLowerCase(Locale.ROOT)
                                            .replaceAll("[^a-z0-9_]", "_")
                                    + "_guide");
                            boolean ok = WindFolder.saveGuide(
                                    file, GuideDef.name(choice()).getString(), GuideDef.mine(choice()));
                            // chosen at once: its page has its name, and lets it be changed again
                            if (ok) pick("guidingwind:" + file);
                            message = ok ? null : Component.translatable("screen.guidingwind.workshop.export_failed");
                            rebuildWidgets();
                        })
                        .bounds(x2, y2 + row * 5, w, 18)
                        .build(Leather.Strip::new));
            if (!saved && !board)
                addRenderableWidget(Button.builder(
                                Component.translatable("screen.guidingwind.workshop.folder"),
                                b -> Util.getPlatform().openPath(WindFolder.ensure()))
                        .bounds(x2, y2 + row * 6, w, 18)
                        .build(Leather.Strip::new));
        }
        if (mine) {
            int y8 = 28 + row * 8 + 4;
            var held = GuideDef.mine(choice()).held();
            if (!board)
                addRenderableWidget(Button.builder(
                                Component.translatable(
                                        "screen.guidingwind.guide.holds",
                                        held.isEmpty()
                                                ? Component.translatable("screen.guidingwind.guide.nothing")
                                                : held.getHoverName()),
                                b -> minecraft.setScreen(IdPickerScreen.items(this, id -> {
                                    ClientConfig.GUIDE_HOLDS.set(id);
                                    rebuildWidgets();
                                })))
                        .bounds(x, y8, w, 18)
                        .build(Leather.Strip::new));
            addRenderableWidget(
                            new Leather.Groove(
                                    x2, y8, w, 18, Component.empty(), (ClientConfig.GUIDE_LIGHT.get() + 1) / 16.0) {
                                {
                                    updateMessage();
                                }

                                private int level() {
                                    return (int) Math.round(value * 16) - 1;
                                }

                                @Override
                                protected void updateMessage() {
                                    setMessage(Component.translatable(
                                            "screen.guidingwind.guide.light",
                                            level() < 0
                                                    ? Component.translatable("screen.guidingwind.guide.light_auto")
                                                    : level() == 0
                                                            ? Component.translatable("options.off")
                                                            : Component.literal(String.valueOf(level()))));
                                }

                                @Override
                                protected void applyValue() {
                                    ClientConfig.GUIDE_LIGHT.set(level());
                                }
                            })
                    .setTooltip(Tooltip.create(Component.translatable("screen.guidingwind.guide.light_hint")));
        }
        sure = false;
        int wx = 272, side = window();
        if (board && side > 70) { // where it may lead: at least one place
            var poster = GuideAccess.poster(choice());
            List<String> now = poster.places().isEmpty() ? WindPacks.PLACES : poster.places();
            int py = 28 + side * 2 / 3 + 4 + 36, pw = (side - 6) / 4;
            for (int i = 0; i < 4; i++) {
                String pl = WindPacks.PLACES.get(i);
                boolean on = now.contains(pl);
                addRenderableWidget(Button.builder(
                                Component.literal((on ? "\u2714 " : "")
                                        + Component.translatable("screen.guidingwind.place." + pl + ".short")
                                                .getString()),
                                b -> {
                                    List<String> next = new ArrayList<>(now);
                                    if (!next.remove(pl)) next.add(pl);
                                    if (next.isEmpty()) return; // somewhere at least
                                    var data = new CompoundTag();
                                    data.putString("places", String.join(",", next));
                                    PacketDistributor.sendToServer(new GuideEditPayload("edit", poster.key(), data));
                                    placesSent = System.currentTimeMillis();
                                })
                        .bounds(wx + i * (pw + 2), py, pw, 18)
                        .tooltip(Tooltip.create(Component.translatable("screen.guidingwind.guide.places_hint")))
                        .build(Leather.Strip::new));
            }
        }
        if (side > 70 && !choice().isEmpty()) {
            int by = 28 + side * 2 / 3 + 4;
            addRenderableWidget(Button.builder(
                            Component.literal("<"), b -> scene = Math.floorMod(scene - 1, GuideScene.NAMES.size()))
                    .bounds(wx, by, 20, 18)
                    .build(Leather.Strip::new));
            addRenderableWidget(
                    Button.builder(Component.literal(">"), b -> scene = (scene + 1) % GuideScene.NAMES.size())
                            .bounds(wx + side - 20, by, 20, 18)
                            .build(Leather.Strip::new));
        }
        if (mine)
            addRenderableWidget(Button.builder(Component.translatable("screen.guidingwind.guide.reset"), b -> {
                        for (var v : List.of(
                                ClientConfig.GUIDE_NEAREST,
                                ClientConfig.GUIDE_FARTHEST,
                                ClientConfig.GUIDE_FASTER,
                                ClientConfig.GUIDE_LIVELINESS,
                                ClientConfig.GUIDE_SIZE)) v.set(v.getDefault());
                        ClientConfig.GUIDE_LIGHT.set(ClientConfig.GUIDE_LIGHT.getDefault());
                        ClientConfig.GUIDE_HOLDS.set("");
                        ClientConfig.GUIDE_GHOST.set(ClientConfig.GUIDE_GHOST.getDefault());
                        ClientConfig.GUIDE_ACROSS.set(ClientConfig.GUIDE_ACROSS.getDefault());
                        ClientConfig.GUIDE_WIND.set(ClientConfig.GUIDE_WIND.getDefault());
                        // the creature decides again
                        ClientConfig.GUIDE_MOVES.set(ClientConfig.GUIDE_MOVES.getDefault());
                        message = Component.translatable("screen.guidingwind.guide.reset_done");
                        rebuildWidgets();
                    })
                    .bounds(x, 28 + row * 9 + 6, w, 18)
                    .build(Leather.Strip::new));
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
                .bounds(mine ? x2 : x, 28 + row * 9 + 6, mine ? w : w * 2 + 6, 18)
                .build(Leather.Strip::new));
    }

    private String file() {
        return choice().substring(choice().indexOf(':') + 1); // a pack's file, or poster/<key>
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
        for (String m : ClientConfig.GUIDE_MOVES.get().split(","))
            if (GuideDef.MOVES.contains(m.trim())) l.add(m.trim());
        return l;
    }

    private static Component onOff(Component name, boolean on) {
        return Component.literal("")
                .append(name)
                .append(": ")
                .append(Component.translatable(on ? "options.on" : "options.off"));
    }

    /** With nothing chosen, the creature decides: shown as such. */
    private static Component move(String m) {
        Component name = Component.translatable("screen.guidingwind.guide.move." + m);
        return ClientConfig.GUIDE_MOVES.get().isBlank()
                ? Component.literal("")
                        .append(name)
                        .append(": ")
                        .append(Component.translatable("screen.guidingwind.guide.auto_short"))
                : onOff(name, moves().contains(m));
    }

    private void toggle(int x, int y, int w, String key, ModConfigSpec.BooleanValue v) {
        Supplier<Component> text = () -> onOff(Component.translatable("screen.guidingwind.guide." + key), v.get());
        addRenderableWidget(Button.builder(text.get(), b -> {
                    v.set(!v.get());
                    b.setMessage(text.get());
                })
                .bounds(x, y, w, 18)
                .build(Leather.Strip::new));
    }

    private void slider(int x, int y, int w, String key, ModConfigSpec.DoubleValue setting, double min, double max) {
        addRenderableWidget(
                new Leather.Groove(
                        x, y, w, 18, Component.empty(), Mth.clamp((setting.get() - min) / (max - min), 0, 1)) {
                    {
                        updateMessage();
                    }

                    @Override
                    protected void updateMessage() {
                        setMessage(Component.translatable(
                                "screen.guidingwind.guide." + key,
                                String.format(
                                        Locale.ROOT, max - min > 5 ? "%.1f" : "%.2f", min + value * (max - min))));
                    }

                    @Override
                    protected void applyValue() {
                        setting.set(Math.round((min + value * (max - min)) * 100) / 100.0);
                    }
                });
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        Leather.panel(g, 0, 0, 266, 28 + 20 * 10 + 10);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawString(font, title, 10, 12, Palette.TEXT, false);
        Component note = choice().isEmpty()
                ? Component.translatable("screen.guidingwind.guide.wind")
                : fromPack() && !own() ? Component.translatable("screen.guidingwind.guide.pack") : null;
        if (note != null) graphics.drawWordWrap(font, note, 10, 56, 246, Palette.TEXT);
        int wx = 272, side = window();
        GuideDef guide = own() && rest != null && editing.equals(file()) ? live() : GuideDef.of(choice());
        if (side <= 70 || choice().isEmpty()) return;
        String name = GuideScene.NAMES.get(scene);
        Component why = guide == null
                ? Component.translatable("screen.guidingwind.guide.none")
                : GuidePreview.draw(graphics, wx, 28, wx + side, 28 + side * 2 / 3, name, guide);
        int by = 28 + side * 2 / 3 + 4;
        graphics.drawCenteredString(
                font,
                Component.translatable("screen.guidingwind.guide.scene." + name),
                wx + side / 2,
                by + 5,
                Palette.WHITE);
        if (message != null) why = message;
        if (why == null && guide != null && unmoving(guide))
            why = Component.translatable("screen.guidingwind.guide.no_walk");
        if (poster()) {
            graphics.drawString(
                    font, Component.translatable("screen.guidingwind.guide.places"), wx, by + 25, Palette.TEXT, false);
            if (why != null) graphics.drawWordWrap(font, why, wx, by + 60, side, Palette.WARNING);
        } else if (why != null) graphics.drawWordWrap(font, why, wx, by + 24, side, Palette.WARNING);
    }

    /** The server answers a change of places: the buttons show it. */
    private long placesSent;

    @Override
    public void tick() {
        super.tick();
        if (placesSent > 0 && System.currentTimeMillis() - placesSent > 150) {
            placesSent = 0;
            rebuildWidgets();
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void removed() {
        keep(); // the saved guide keeps its changes; the player's own settings come back
        editing = "";
        if (aside != null) aside.toConfig();
        aside = null;
        GuidePreview.clear();
        ClientConfig.SPEC.save();
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    /** A GeckoLib model whose pack has no animation at all. */
    private static boolean unmoving(GuideDef d) {
        String m = d.subject();
        return m.startsWith("gecko:") && ModList.get().isLoaded("geckolib") && GeckoWinds.still(m.substring(6));
    }

    /** A model's files, its animation among them, dropped on the window. */
    @Override
    public void onFilesDrop(List<Path> files) {
        message = Component.translatable("screen.guidingwind.workshop.imported", WindFolder.importFiles(files));
    }
}
