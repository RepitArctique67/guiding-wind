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
    /** The two columns, the row of the creature, the first row of settings, and the window at the right. */
    private static final int X = 10, W = 120, X2 = X + W + 6, TOP = 28, ROW = 20, FIRST_ROW = TOP + ROW + 4;

    private static final int WINDOW_X = 272;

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
        follow();
        whichGuide();
        boolean mine = !choice().isEmpty() && (!fromPack() || own());
        if (mine) {
            moves(FIRST_ROW);
            distances(FIRST_ROW);
            fileButtons(FIRST_ROW + 5 * ROW);
            if (!poster()) held(FIRST_ROW + 7 * ROW);
            light(X2, FIRST_ROW + 7 * ROW);
        }
        sure = false;
        if (window() > 70) {
            if (poster()) places();
            if (!choice().isEmpty()) scenes();
        }
        bottom(FIRST_ROW + 8 * ROW + 2, mine);
    }

    /** The creature, at the top. A poster's changes in creative only. */
    private void whichGuide() {
        var who = addRenderableWidget(Leather.button(
                X,
                TOP,
                W * 2 + 6,
                Component.translatable("screen.guidingwind.guide", GuideDef.name(choice())),
                b -> minecraft.setScreen(IdPickerScreen.guides(this, id -> {
                    keep();
                    pick(id);
                    ClientConfig.SPEC.save();
                    rebuildWidgets();
                }))));
        who.active = fixed == null || poster() && GuideAccess.creative();
    }

    /** Left column: how the creature moves, and what goes with it. */
    private void moves(int y) {
        for (String move : GuideDef.MOVES) {
            addRenderableWidget(Leather.button(X, y, W, move(move), b -> {
                List<String> l = new ArrayList<>(moves());
                if (!l.remove(move)) l.add(move);
                ClientConfig.GUIDE_MOVES.set(l.isEmpty() ? "walk" : String.join(",", l));
                rebuildWidgets();
            }));
            y += ROW;
        }
        addRenderableWidget(Leather.button(X, y, W, Component.translatable("screen.guidingwind.guide.auto"), b -> {
            ClientConfig.GUIDE_MOVES.set("");
            rebuildWidgets();
        }));
        y += ROW;
        toggle(X, y, W / 2 - 1, "ghost", ClientConfig.GUIDE_GHOST);
        toggle(X + W / 2 + 1, y, W / 2 - 1, "across", ClientConfig.GUIDE_ACROSS);
        y += ROW;
        toggle(X, y, W, "windtoo", ClientConfig.GUIDE_WIND);
    }

    /** Right column: how far ahead it goes, how fast, how lively, how big. */
    private void distances(int y) {
        slider(X2, y, W, "nearest", ClientConfig.GUIDE_NEAREST, 1.5, 12);
        slider(X2, y + ROW, W, "farthest", ClientConfig.GUIDE_FARTHEST, 4, 32);
        slider(X2, y + ROW * 2, W, "faster", ClientConfig.GUIDE_FASTER, 1, 1.6);
        slider(X2, y + ROW * 3, W, "liveliness", ClientConfig.GUIDE_LIVELINESS, 0, 2);
        slider(X2, y + ROW * 4, W, "size", ClientConfig.GUIDE_SIZE, 0.3, 3);
    }

    /** A saved guide: its name, and Delete (every change is kept by itself). A creature: Save this guide, and the folder. */
    private void fileButtons(int y) {
        if (own()) {
            var box = new EditBox(font, X2, y, W, 18, Component.translatable("screen.guidingwind.workshop.name"));
            box.setMaxLength(24);
            box.setValue(name);
            box.setResponder(s -> name = s.trim());
            addRenderableWidget(box);
            addRenderableWidget(Leather.button(
                    X2, y + ROW, W, Component.translatable("screen.guidingwind.guide.delete"), this::delete));
        } else if (!poster()) {
            addRenderableWidget(Leather.button(
                    X2, y, W, Component.translatable("screen.guidingwind.guide.save"), b -> saveAsGuide()));
            addRenderableWidget(Leather.button(
                    X2,
                    y + ROW,
                    W,
                    Component.translatable("screen.guidingwind.workshop.folder"),
                    b -> Util.getPlatform().openPath(WindFolder.ensure())));
        }
    }

    private void delete(Button button) {
        if (!sure) { // asked twice
            sure = true;
            button.setMessage(Component.translatable("screen.guidingwind.workshop.delete_sure"));
            return;
        }
        String subject = rest.subject(), gone = choice();
        editing = "";
        pick(subject);
        WindFolder.deleteGuide(gone);
        rebuildWidgets();
    }

    private void saveAsGuide() {
        String file = free(
                choice().replaceAll(".*[:/]", "").toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "_") + "_guide");
        boolean ok = WindFolder.saveGuide(file, GuideDef.name(choice()).getString(), GuideDef.mine(choice()));
        // chosen at once: its page has its name, and lets it be changed again
        if (ok) pick("guidingwind:" + file);
        message = ok ? null : Component.translatable("screen.guidingwind.workshop.export_failed");
        rebuildWidgets();
    }

    /** What the creature holds. */
    private void held(int y) {
        var held = GuideDef.mine(choice()).held();
        addRenderableWidget(Leather.button(
                X,
                y,
                W,
                Component.translatable(
                        "screen.guidingwind.guide.holds",
                        held.isEmpty()
                                ? Component.translatable("screen.guidingwind.guide.nothing")
                                : held.getHoverName()),
                b -> minecraft.setScreen(IdPickerScreen.items(this, id -> {
                    ClientConfig.GUIDE_HOLDS.set(id);
                    rebuildWidgets();
                }))));
    }

    /** The light around it: automatic, off, or 1 to 15. */
    private void light(int x, int y) {
        addRenderableWidget(
                        new Leather.Groove(
                                x, y, W, 18, Component.empty(), (ClientConfig.GUIDE_LIGHT.get() + 1) / 16.0) {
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

    /** A poster's: the kinds of place where it may lead, at least one. */
    private void places() {
        var poster = GuideAccess.poster(choice());
        List<String> now = poster.places().isEmpty() ? WindPacks.PLACES : poster.places();
        int wx = WINDOW_X, y = underWindow() + 36, w = (window() - 6) / 4;
        for (int i = 0; i < 4; i++) {
            String pl = WindPacks.PLACES.get(i);
            boolean on = now.contains(pl);
            addRenderableWidget(Leather.button(
                            wx + i * (w + 2),
                            y,
                            w,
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
                            }))
                    .setTooltip(Tooltip.create(Component.translatable("screen.guidingwind.guide.places_hint")));
        }
    }

    /** The arrows under the window: from one scene to the next. */
    private void scenes() {
        int y = underWindow(), count = GuideScene.NAMES.size();
        addRenderableWidget(
                Leather.button(WINDOW_X, y, 20, Component.literal("<"), b -> scene = Math.floorMod(scene - 1, count)));
        addRenderableWidget(Leather.button(
                WINDOW_X + window() - 20, y, 20, Component.literal(">"), b -> scene = (scene + 1) % count));
    }

    private void bottom(int y, boolean mine) {
        if (mine)
            addRenderableWidget(
                    Leather.button(X, y, W, Component.translatable("screen.guidingwind.guide.reset"), b -> reset()));
        addRenderableWidget(Leather.button(
                mine ? X2 : X, y, mine ? W : W * 2 + 6, Component.translatable("gui.done"), b -> onClose()));
    }

    private void reset() {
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

    /** The side of the window that shows the creature, at the right. */
    private int window() {
        return Math.min(220, width - 278);
    }

    private int underWindow() {
        return TOP + window() * 2 / 3 + 4;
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
        Leather.panel(g, 0, 0, 266, TOP + ROW * 10 + 10);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawString(font, title, 10, 12, Palette.TEXT, false);
        Component note = choice().isEmpty()
                ? Component.translatable("screen.guidingwind.guide.wind")
                : fromPack() && !own() ? Component.translatable("screen.guidingwind.guide.pack") : null;
        if (note != null) graphics.drawWordWrap(font, note, 10, 56, 246, Palette.TEXT);
        int wx = WINDOW_X, side = window();
        GuideDef guide = own() && rest != null && editing.equals(file()) ? live() : GuideDef.of(choice());
        if (side <= 70 || choice().isEmpty()) return;
        String name = GuideScene.NAMES.get(scene);
        Component why = guide == null
                ? Component.translatable("screen.guidingwind.guide.none")
                : GuidePreview.draw(graphics, wx, TOP, wx + side, TOP + side * 2 / 3, name, guide);
        int by = underWindow();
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
