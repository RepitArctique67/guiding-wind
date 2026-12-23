package com.repit.guidingwind.client.wind;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.repit.guidingwind.client.screen.Leather;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.ByteTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.NumericTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.chat.Component;

/**
 * The settings of the particles of the mix that have some (a colour, a size, a block...), one particle at a time. The
 * controls come from {@link ParticleSettings}; the text box always holds everything, for what has no control. Only
 * settings the particle accepts are kept, and they show at once in the window on the right.
 */
public class ParticleSettingsScreen extends Screen {
    private static final int X = 10, W = 120, X2 = X + W + 6, Y = 52, ROW = 20, ROWS = 6;

    private final Screen parent;
    private final String style;
    /** Places in the mix of the particles that have settings. */
    private final List<Integer> places = new ArrayList<>();

    private int index, page;
    private CompoundTag value;
    private ParticleSettings type;
    private List<ParticleSettings.Field> fields = List.of();
    private Component error;
    private EditBox text;
    private String last = "";
    private boolean writing; // the text box is being filled by the controls

    ParticleSettingsScreen(Screen parent, String style) {
        super(Component.translatable("screen.guidingwind.settings"));
        this.parent = parent;
        this.style = style;
        List<String> mix = mix();
        for (int i = 0; i < mix.size(); i++) if (WindParticles.hasSettings(mix.get(i))) places.add(i);
        load();
    }

    private List<String> mix() {
        return WindPacks.of(style).particles();
    }

    /** True if a particle of the mix has settings. */
    static boolean useful(String style) {
        return WindPacks.of(style).particles().stream().anyMatch(WindParticles::hasSettings);
    }

    private String entry() {
        return mix().get(places.get(index));
    }

    private void load() {
        page = 0;
        error = null;
        type = new ParticleSettings(
                BuiltInRegistries.PARTICLE_TYPE.get(WindParticles.id(entry())), Minecraft.getInstance().level);
        value = WindParticles.settings(entry());
        if (value != null && type.error(value) != null) error = type.problem(value);
        fields = value == null || error != null ? List.of() : type.fields(value);
    }

    /** New settings: kept only if the particle takes them. */
    private boolean apply(CompoundTag v) {
        error = type.problem(v);
        if (error != null) return false;
        value = v;
        List<String> mix = new ArrayList<>(mix());
        mix.set(places.get(index), WindParticles.id(entry()) + v.toString());
        WindPacks.tweak(WindPacks.raw(style).withParticles(mix));
        return true;
    }

    /** From a control: the text box follows. */
    private void set(CompoundTag v) {
        if (!apply(v)) return;
        writing = true;
        text.setValue(value.toString());
        text.moveCursorToStart(false);
        writing = false;
        last = text.getValue();
    }

    private void typed(String s) {
        if (writing || s.equals(last)) return; // only the cursor moved
        last = s;
        CompoundTag v;
        try {
            v = TagParser.parseTag(s.trim());
        } catch (CommandSyntaxException e) {
            error = Component.literal(e.getMessage());
            return;
        }
        if (!apply(v)) return;
        fields = type.fields(value);
        rebuildWidgets(); // the controls follow; the box keeps what was typed
    }

    @Override
    protected void init() {
        build();
        Leather.autoTips(children()); // an explanation on every setting
        for (var c : children()) // the particle's own fields have no fixed name: one general explanation
        if (c instanceof AbstractWidget w
                    && w.getTooltip() == null
                    && w.active
                    && !w.getMessage()
                            .getString()
                            .equals(Component.translatable("gui.done").getString())
                    && !w.getMessage().getString().matches("[<>]"))
                w.setTooltip(Tooltip.create(Component.translatable("screen.guidingwind.settings.field.tip")));
    }

    private void build() {
        boolean focus = text != null && text.isFocused();
        int cursor = text == null ? 0 : text.getCursorPosition();
        String had = focus ? text.getValue() : value == null ? "" : value.toString();
        if (places.size() > 1) {
            addRenderableWidget(Button.builder(Component.literal("<"), b -> go(-1))
                    .bounds(X, 28, 20, 18)
                    .build(Leather.Strip::new));
            addRenderableWidget(Button.builder(Component.literal(">"), b -> go(1))
                    .bounds(X2 + W - 20, 28, 20, 18)
                    .build(Leather.Strip::new));
        }
        // Each control takes a place, a colour takes three; they fill the left column, then the right one, then a page.
        int place = 0, from = page * ROWS * 2;
        for (var f : fields) {
            int size = f.kind() == ParticleSettings.Kind.COLOR ? 3 : 1;
            if (place % ROWS + size > ROWS) place += ROWS - place % ROWS;
            int at = place - from;
            place += size;
            if (at < 0 || at >= ROWS * 2) continue;
            control(f, at / ROWS == 0 ? X : X2, Y + at % ROWS * ROW);
        }
        int pages = Math.max(1, (place + ROWS * 2 - 1) / (ROWS * 2)), y = Y + ROWS * ROW;
        text = new EditBox(font, X, y, W * 2 + 6, 18, title);
        text.setMaxLength(4000);
        text.setHint(Component.translatable("screen.guidingwind.settings.hint"));
        text.setValue(had);
        addRenderableWidget(text);
        if (focus) {
            setFocused(text);
            text.setCursorPosition(cursor);
            text.setHighlightPos(cursor);
        } else text.moveCursorToStart(false);
        last = had;
        text.setResponder(this::typed); // last: moving the cursor also calls it
        y += ROW + 24;
        addRenderableWidget(Button.builder(Component.translatable("screen.guidingwind.settings.default"), b -> {
                    CompoundTag v = ParticleSettings.defaults(
                            BuiltInRegistries.PARTICLE_TYPE.get(WindParticles.id(entry())), minecraft.level);
                    if (v == null) return;
                    setFocused(null);
                    text.setFocused(false);
                    if (apply(v.copy())) {
                        fields = type.fields(value);
                        rebuildWidgets();
                    }
                })
                .bounds(X, y, W / 2 - 2, 18)
                .build(Leather.Strip::new));
        if (pages > 1)
            addRenderableWidget(
                    Button.builder(Component.translatable("screen.guidingwind.settings.page", page + 1, pages), b -> {
                                page = (page + 1) % pages;
                                rebuildWidgets();
                            })
                            .bounds(X + W / 2 + 2, y, W / 2 - 2, 18)
                            .build(Leather.Strip::new));
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
                .bounds(X2, y, W, 18)
                .build(Leather.Strip::new));
    }

    private void go(int step) {
        index = Math.floorMod(index + step, places.size());
        text = null;
        load();
        rebuildWidgets();
    }

    /** A field's own name, translated when it is a common one. */
    private static Component label(String name) {
        String plain =
                name.replaceAll("([a-z])([A-Z])", "$1 $2").replace('_', ' ').toLowerCase(Locale.ROOT);
        return Component.translatableWithFallback(
                "guidingwind.setting." + name.toLowerCase(Locale.ROOT),
                Character.toUpperCase(plain.charAt(0)) + plain.substring(1));
    }

    private void control(ParticleSettings.Field f, int x, int y) {
        List<String> p = f.paths().getFirst();
        Component name = label(f.name());
        switch (f.kind()) {
            case COLOR -> {
                for (int c = 0; c < 3; c++) {
                    int part = c;
                    String key = "screen.guidingwind.workshop." + (c == 0 ? "red" : c == 1 ? "green" : "blue");
                    Function<Integer, Component> say = v -> f.name().equals("color")
                            ? Component.translatable(key, v)
                            : Component.literal("").append(name).append(" - ").append(Component.translatable(key, v));
                    addRenderableWidget(new Slider(x, y + c * ROW, ParticleSettings.color(value, f)[c], say, v -> {
                        float[] rgb = ParticleSettings.color(value, f);
                        rgb[part] = v;
                        set(ParticleSettings.withColor(value, f, rgb));
                    }));
                }
            }
            case SWITCH -> addRenderableWidget(Button.builder(onOff(name, on(p)), b -> {
                        set(ParticleSettings.with(value, p, ByteTag.valueOf(!on(p))));
                        b.setMessage(onOff(name, on(p)));
                    })
                    .bounds(x, y, W, 18)
                    .build(Leather.Strip::new));
            case NUMBER -> {
                var box = new EditBox(font, x + W - 50, y, 50, 18, name);
                var n = (NumericTag) ParticleSettings.get(value, p);
                box.setValue(
                        f.whole()
                                ? String.valueOf(n.getAsLong())
                                : String.valueOf(Math.round(n.getAsDouble() * 1000) / 1000.0));
                box.setResponder(s -> {
                    try {
                        set(ParticleSettings.with(
                                value,
                                p,
                                f.whole()
                                        ? IntTag.valueOf(Integer.parseInt(s.trim()))
                                        : FloatTag.valueOf(
                                                Float.parseFloat(s.trim().replace(',', '.')))));
                    } catch (NumberFormatException e) {
                        error = Component.translatable("screen.guidingwind.settings.number", name);
                    }
                    box.setTextColor(error == null ? 0xE0E0E0 : 0xFF6060);
                });
                addRenderableWidget(box);
                var line = new StringWidget(
                        x, y, W - 54, 18, Component.literal(font.plainSubstrByWidth(name.getString(), W - 54)), font);
                addRenderableOnly(line.alignLeft());
            }
            default -> addRenderableWidget(Button.builder(
                            picked(name, p),
                            b -> minecraft.setScreen(new IdPickerScreen(this, f.kind(), id -> {
                                set(ParticleSettings.with(value, p, StringTag.valueOf(id)));
                                rebuildWidgets();
                            })))
                    .bounds(x, y, W, 18)
                    .build(Leather.Strip::new));
        }
    }

    private Component picked(Component name, List<String> p) {
        String id = String.valueOf(ParticleSettings.get(value, p) instanceof StringTag s ? s.getAsString() : "?");
        return Component.literal("")
                .append(
                        p.getLast().equals("Name") || p.getLast().equals("id")
                                ? label(p.size() > 1 ? p.get(p.size() - 2) : p.getLast())
                                : name)
                .append(": " + id.substring(id.indexOf(':') + 1));
    }

    private static Component onOff(Component name, boolean on) {
        return Component.literal("")
                .append(name)
                .append(": ")
                .append(Component.translatable(on ? "options.on" : "options.off"));
    }

    private boolean on(List<String> p) {
        return ParticleSettings.get(value, p) instanceof NumericTag n && n.getAsByte() != 0;
    }

    private static final class Slider extends Leather.Groove {
        private final Function<Integer, Component> say;
        private final Consumer<Float> put;

        Slider(int x, int y, double v, Function<Integer, Component> say, Consumer<Float> put) {
            super(x, y, W, 18, Component.empty(), Math.max(0, Math.min(1, v)));
            this.say = say;
            this.put = put;
            updateMessage();
        }

        @Override
        protected void updateMessage() {
            setMessage(say.apply((int) Math.round(value * 255)));
        }

        @Override
        protected void applyValue() {
            put.accept((float) value);
        }
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        Leather.panel(g, 0, 0, 266, Y + (ROWS + 2) * ROW + 28);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        g.drawString(font, title, 10, 12, 0xFFE8DCC0, false);
        g.drawCenteredString(
                font,
                font.plainSubstrByWidth(String.valueOf(WindParticles.id(entry())), 200),
                X + W + 3,
                33,
                0xFFFFFFFF);
        if (fields.isEmpty())
            g.drawWordWrap(
                    font,
                    value == null
                            ? Component.translatable(
                                    "screen.guidingwind.settings.unknown", String.join(", ", type.names()))
                            : Component.translatable("screen.guidingwind.settings.text_only"),
                    X,
                    Y + 4,
                    W * 2 + 6,
                    0xFFE8DCC0);
        if (error != null) {
            var lines = font.split(error, W * 2 + 6);
            for (int i = 0; i < Math.min(2, lines.size()); i++)
                g.drawString(font, lines.get(i), X, Y + (ROWS + 1) * ROW + 2 + i * 10, 0xFFFF7060, false);
        }
        int wx = 272,
                side =
                        Math.min(
                                150,
                                Math.min(
                                        width - wx - 6,
                                        52 + 6 * 20 - 28)); // the same window as the workshop's, this particle alone
        if (side > 70)
            WindPreview3D.draw(
                    g, wx, 28, wx + side, 28 + side, style, WindPacks.of(style).withParticles(List.of(entry())));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void removed() {
        PreviewParticles.clear();
    }

    @Override
    public void onClose() {
        WindPacks.save(); // only right settings ever reach the mix
        minecraft.setScreen(parent);
    }
}
