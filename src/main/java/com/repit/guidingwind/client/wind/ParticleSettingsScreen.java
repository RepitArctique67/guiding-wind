package com.repit.guidingwind.client.wind;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.repit.guidingwind.client.Palette;
import com.repit.guidingwind.client.screen.Leather;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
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
    private boolean apply(CompoundTag values) {
        error = type.problem(values);
        if (error != null) return false;
        value = values;
        List<String> mix = new ArrayList<>(mix());
        mix.set(places.get(index), WindParticles.id(entry()) + values.toString());
        WindPacks.tweak(WindPacks.raw(style).withParticles(mix));
        return true;
    }

    /** From a control: the text box follows. */
    private void set(CompoundTag values) {
        if (!apply(values)) return;
        writing = true;
        text.setValue(value.toString());
        text.moveCursorToStart(false);
        writing = false;
        last = text.getValue();
    }

    private void typed(String text) {
        if (writing || text.equals(last)) return; // only the cursor moved
        last = text;
        CompoundTag values;
        try {
            values = TagParser.parseTag(text.trim());
        } catch (CommandSyntaxException e) {
            error = Component.literal(e.getMessage());
            return;
        }
        if (!apply(values)) return;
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
        if (places.size() > 1) {
            addRenderableWidget(Leather.button(X, 28, 20, Component.literal("<"), b -> go(-1)));
            addRenderableWidget(Leather.button(X2 + W - 20, 28, 20, Component.literal(">"), b -> go(1)));
        }
        int pages = controls();
        textBox(Y + ROWS * ROW);
        bottom(Y + (ROWS + 1) * ROW + 24, pages);
    }

    /** The controls of this page: each takes a place, a colour takes three; they fill the left column, then the right one. Returns how many pages there are. */
    private int controls() {
        int place = 0, from = page * ROWS * 2;
        for (var field : fields) {
            int size = field.kind() == ParticleSettings.Kind.COLOR ? 3 : 1;
            if (place % ROWS + size > ROWS) place += ROWS - place % ROWS;
            int at = place - from;
            place += size;
            if (at < 0 || at >= ROWS * 2) continue;
            control(field, at / ROWS == 0 ? X : X2, Y + at % ROWS * ROW);
        }
        return Math.max(1, (place + ROWS * 2 - 1) / (ROWS * 2));
    }

    /** Everything as text; what is being typed stays, with its cursor, when the page is built again. */
    private void textBox(int y) {
        boolean focus = text != null && text.isFocused();
        int cursor = text == null ? 0 : text.getCursorPosition();
        String had = focus ? text.getValue() : value == null ? "" : value.toString();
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
    }

    private void bottom(int y, int pages) {
        addRenderableWidget(Leather.button(
                X, y, W / 2 - 2, Component.translatable("screen.guidingwind.settings.default"), b -> usualSettings()));
        if (pages > 1)
            addRenderableWidget(Leather.button(
                    X + W / 2 + 2,
                    y,
                    W / 2 - 2,
                    Component.translatable("screen.guidingwind.settings.page", page + 1, pages),
                    b -> {
                        page = (page + 1) % pages;
                        rebuildWidgets();
                    }));
        addRenderableWidget(Leather.button(X2, y, W, Component.translatable("gui.done"), b -> onClose()));
    }

    private void usualSettings() {
        CompoundTag values = ParticleSettings.defaults(
                BuiltInRegistries.PARTICLE_TYPE.get(WindParticles.id(entry())), minecraft.level);
        if (values == null) return;
        setFocused(null);
        text.setFocused(false);
        if (apply(values.copy())) {
            fields = type.fields(value);
            rebuildWidgets();
        }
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

    private void control(ParticleSettings.Field field, int x, int y) {
        List<String> path = field.paths().getFirst();
        Component name = label(field.name());
        switch (field.kind()) {
            case COLOR -> colour(field, name, x, y);
            case SWITCH -> addRenderableWidget(Leather.button(x, y, W, onOff(name, on(path)), b -> {
                set(ParticleSettings.with(value, path, ByteTag.valueOf(!on(path))));
                b.setMessage(onOff(name, on(path)));
            }));
            case NUMBER -> number(field, name, x, y);
            default -> addRenderableWidget(Leather.button(
                    x,
                    y,
                    W,
                    picked(name, path),
                    b -> minecraft.setScreen(new IdPickerScreen(this, field.kind(), id -> {
                        set(ParticleSettings.with(value, path, StringTag.valueOf(id)));
                        rebuildWidgets();
                    }))));
        }
    }

    private void colour(ParticleSettings.Field field, Component name, int x, int y) {
        for (int channel = 0; channel < 3; channel++) {
            int part = channel;
            String key = "screen.guidingwind.workshop." + (channel == 0 ? "red" : channel == 1 ? "green" : "blue");
            Function<Integer, Component> say = v -> field.name().equals("color")
                    ? Component.translatable(key, v)
                    : Component.literal("").append(name).append(" - ").append(Component.translatable(key, v));
            addRenderableWidget(
                    new Slider(x, y + channel * ROW, ParticleSettings.color(value, field)[channel], say, v -> {
                        float[] rgb = ParticleSettings.color(value, field);
                        rgb[part] = v;
                        set(ParticleSettings.withColor(value, field, rgb));
                    }));
        }
    }

    private void number(ParticleSettings.Field field, Component name, int x, int y) {
        List<String> path = field.paths().getFirst();
        var box = new EditBox(font, x + W - 50, y, 50, 18, name);
        var number = (NumericTag) ParticleSettings.get(value, path);
        box.setValue(
                field.whole()
                        ? String.valueOf(number.getAsLong())
                        : String.valueOf(Math.round(number.getAsDouble() * 1000) / 1000.0));
        box.setResponder(text -> {
            try {
                set(ParticleSettings.with(
                        value,
                        path,
                        field.whole()
                                ? IntTag.valueOf(Integer.parseInt(text.trim()))
                                : FloatTag.valueOf(Float.parseFloat(text.trim().replace(',', '.')))));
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
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawString(font, title, 10, 12, Palette.TEXT, false);
        graphics.drawCenteredString(
                font,
                font.plainSubstrByWidth(String.valueOf(WindParticles.id(entry())), 200),
                X + W + 3,
                33,
                Palette.WHITE);
        if (fields.isEmpty())
            graphics.drawWordWrap(
                    font,
                    value == null
                            ? Component.translatable(
                                    "screen.guidingwind.settings.unknown", String.join(", ", type.names()))
                            : Component.translatable("screen.guidingwind.settings.text_only"),
                    X,
                    Y + 4,
                    W * 2 + 6,
                    Palette.TEXT);
        if (error != null) {
            var lines = font.split(error, W * 2 + 6);
            for (int i = 0; i < Math.min(2, lines.size()); i++)
                graphics.drawString(font, lines.get(i), X, Y + (ROWS + 1) * ROW + 2 + i * 10, 0xFFFF7060, false);
        }
        // the same window as the workshop's, this particle alone
        int wx = 272, side = Math.min(150, Math.min(width - wx - 6, 52 + 6 * 20 - 28));
        if (side > 70)
            WindPreview3D.draw(
                    graphics,
                    wx,
                    28,
                    wx + side,
                    28 + side,
                    style,
                    WindPacks.of(style).withParticles(List.of(entry())));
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
